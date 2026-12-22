package com.villagebots.village;

import com.villagebots.BotConfig;
import com.villagebots.VillageBots;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;

/**
 * Keeps a village and its travelling bots running when no player is around.
 * Tickets are rebuilt from the village data after every restart, so none can leak.
 */
final class ChunkKeeper {
    private static final int AROUND_BOT = 2;
    /** Spreads loading over time so a new village doesn't freeze the game. */
    private static final int MAX_NEW_PER_UPDATE = 12;

    private final Village village;
    private final Set<Long> held = new HashSet<>();

    ChunkKeeper(Village village) {
        this.village = village;
    }

    static void registerCallback() {
        ForgeChunkManager.setForcedChunkLoadingCallback(VillageBots.MODID, (level, helper) -> {
            for (BlockPos owner : new ArrayList<>(helper.getBlockTickets().keySet())) helper.removeAllTickets(owner);
        });
    }

    void update(ServerLevel level) {
        Set<Long> wanted = wanted();
        List<Long> drop = new ArrayList<>();
        for (Long c : held) if (!wanted.contains(c)) drop.add(c);
        for (Long c : drop) {
            force(level, c, false);
            held.remove(c);
        }
        int added = 0;
        for (Long c : wanted) {
            if (added >= MAX_NEW_PER_UPDATE) break;
            if (held.add(c)) {
                force(level, c, true);
                added++;
            }
        }
    }

    private Set<Long> wanted() {
        Set<Long> out = new LinkedHashSet<>();
        int r = BotConfig.CHUNK_RADIUS.get();
        // People can die or move away while they are unloaded.
        village.positions.keySet().retainAll(village.people.keySet());
        if (village.people.isEmpty()) return out;
        boolean war = village.army.raid() != null || village.army.mobilising();
        // Only travellers and marching armies need real chunks. Everything else is simulated.
        for (var e : village.positions.entrySet()) {
            ChunkPos c = new ChunkPos(e.getValue());
            BlockPos at = c.getWorldPosition();
            boolean travelling = Math.abs(at.getX() - village.center.getX()) > 112 || Math.abs(at.getZ() - village.center.getZ()) > 112;
            if (r > 0 || travelling || war && village.army.soldiers.contains(e.getKey())) square(out, c, AROUND_BOT);
        }
        if (r > 0 || war) square(out, new ChunkPos(village.center), Math.max(r, war ? 3 : 0));
        return out;
    }

    private static void square(Set<Long> out, ChunkPos c, int r) {
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) out.add(ChunkPos.asLong(c.x + x, c.z + z));
        }
    }

    private void force(ServerLevel level, long chunk, boolean add) {
        // The last argument also makes crops and saplings grow without a player nearby.
        ForgeChunkManager.forceChunk(level, VillageBots.MODID, village.center, ChunkPos.getX(chunk), ChunkPos.getZ(chunk), add, true);
    }
}
