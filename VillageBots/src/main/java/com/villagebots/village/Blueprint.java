package com.villagebots.village;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Turns a building type into an ordered list of blocks to place.
 * Local coordinates: y=0 replaces the ground block, the front door faces +z (south).
 * The same type, style and seed always produce the same list, so only an index has to be saved.
 */
public final class Blueprint {
    /** fill: only placed where there is no solid ground yet. paired: placed together with the next step. */
    public record Step(BlockPos pos, BlockState state, boolean fill, boolean paired) {}

    private record Cell(BlockState state, boolean paired) {}

    private final Map<BlockPos, BlockState> solid = new LinkedHashMap<>();
    private final Map<BlockPos, Cell> decor = new LinkedHashMap<>();
    private final Style s;
    private final Random rand;
    private int clearX, clearZ, clearTop;

    private Blueprint(Style style, long seed) {
        this.s = style;
        this.rand = new Random(seed);
        this.rand.nextInt();
    }

    public static List<Step> create(BuildType type, Style style, long seed) {
        Blueprint b = new Blueprint(style, seed);
        switch (type) {
            case PLAZA -> b.plaza();
            case MINE -> b.mine();
            case COTTAGE -> b.cottage();
            case LONGHOUSE -> b.longhouse();
            case FARM -> b.farm();
            case WELL -> b.well();
            case STOREHOUSE -> b.storehouse();
            case SMITHY -> b.smithy();
            case WATCHTOWER -> b.watchtower();
            case LIBRARY -> b.library();
            case HALL -> b.hall();
            case BARRACKS -> b.barracks();
            case MARKET -> b.market();
            case TAVERN -> b.tavern();
        }
        return b.finish();
    }

    private List<Step> finish() {
        List<Step> out = new ArrayList<>();
        // 1. Clear the space, top to bottom.
        for (int y = clearTop; y >= 1; y--) {
            for (int x = -clearX; x <= clearX; x++) {
                for (int z = -clearZ; z <= clearZ; z++) {
                    out.add(new Step(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), false, false));
                }
            }
        }
        // 2. Foundation under everything that touches the ground.
        for (int y = -4; y <= -1; y++) {
            for (BlockPos p : solid.keySet()) {
                if (p.getY() == 0) {
                    out.add(new Step(p.offset(0, y, 0), Blocks.COBBLESTONE.defaultBlockState(), true, false));
                }
            }
        }
        // 3. Structure, layer by layer. 4. Furniture and other things that need support.
        solid.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()))
                .forEach(e -> out.add(new Step(e.getKey(), e.getValue(), false, false)));
        decor.forEach((p, c) -> out.add(new Step(p, c.state, false, c.paired)));
        return out;
    }

    // ---- helpers ----

    private void clear(int x, int z, int top) {
        clearX = x;
        clearZ = z;
        clearTop = top;
    }

    private void set(int x, int y, int z, BlockState state) {
        solid.put(new BlockPos(x, y, z), state);
    }

    private void set(int x, int y, int z, Block block) {
        set(x, y, z, block.defaultBlockState());
    }

    private void remove(int x, int y, int z) {
        solid.remove(new BlockPos(x, y, z));
    }

    private void deco(int x, int y, int z, BlockState state) {
        decor.put(new BlockPos(x, y, z), new Cell(state, false));
    }

    private void deco(int x, int y, int z, Block block) {
        deco(x, y, z, block.defaultBlockState());
    }

    private void wallTorch(int x, int y, int z, Direction awayFromWall) {
        deco(x, y, z, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, awayFromWall));
    }

    private void door(int x, int z) {
        remove(x, 1, z);
        remove(x, 2, z);
        BlockState d = s.door.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        decor.put(new BlockPos(x, 1, z), new Cell(d.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), true));
        decor.put(new BlockPos(x, 2, z), new Cell(d.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), false));
    }

    /** Bed with its foot at (x,z) and its head one block further north. */
    private void bed(int x, int z, Block bed) {
        BlockState b = bed.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        decor.put(new BlockPos(x, 1, z), new Cell(b.setValue(BedBlock.PART, BedPart.FOOT), true));
        decor.put(new BlockPos(x, 1, z - 1), new Cell(b.setValue(BedBlock.PART, BedPart.HEAD), false));
    }

    private Block bedColor() {
        Block[] beds = {Blocks.RED_BED, Blocks.BLUE_BED, Blocks.GREEN_BED, Blocks.YELLOW_BED, Blocks.CYAN_BED, Blocks.ORANGE_BED, Blocks.WHITE_BED};
        return beds[rand.nextInt(beds.length)];
    }

    private void window(int x, int y, int z) {
        set(x, y, z, Blocks.GLASS_PANE);
    }

    private BlockState beam(Direction.Axis axis) {
        return s.log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
    }

    /** Floor, walls, corner posts and a gabled roof whose ridge runs along x. */
    private void shell(int hx, int hz, int top, Block wall, Block base) {
        clear(hx + 1, hz + 1, top + hz + 2);
        for (int x = -hx; x <= hx; x++) {
            for (int z = -hz; z <= hz; z++) {
                boolean edge = Math.abs(x) == hx || Math.abs(z) == hz;
                boolean corner = Math.abs(x) == hx && Math.abs(z) == hz;
                set(x, 0, z, edge ? Blocks.COBBLESTONE : s.floor);
                if (edge) {
                    for (int y = 1; y <= top; y++) {
                        set(x, y, z, corner ? s.log : y == 1 ? base : wall);
                    }
                }
            }
        }
        for (int x = -hx + 1; x < hx; x++) {
            set(x, top, hz, beam(Direction.Axis.X));
            set(x, top, -hz, beam(Direction.Axis.X));
        }
        for (int i = 0; i <= hz; i++) {
            int z = hz + 1 - i;
            int y = top + i;
            for (int x = -hx - 1; x <= hx + 1; x++) {
                set(x, y, z, s.stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
                set(x, y, -z, s.stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
            }
            for (int g = -z + 1; g < z && i > 0; g++) {
                set(hx, y, g, wall);
                set(-hx, y, g, wall);
            }
        }
        for (int x = -hx - 1; x <= hx + 1; x++) {
            set(x, top + hz + 1, 0, s.slab);
        }
        window(hx, top + 1, 0);
        window(-hx, top + 1, 0);
    }

    private void frontDoor(int hz) {
        door(0, hz);
        wallTorch(1, 2, hz + 1, Direction.SOUTH);
        wallTorch(-1, 2, hz + 1, Direction.SOUTH);
    }

    // ---- buildings ----

    private Block randomBase() {
        return rand.nextBoolean() ? Blocks.COBBLESTONE : s.wall;
    }

    private void cottage() {
        shell(3, 3, 3, s.wall, randomBase());
        window(2, 2, 3);
        window(-2, 2, 3);
        window(3, 2, 0);
        window(-3, 2, 0);
        window(0, 2, -3);
        frontDoor(3);
        Block bed = bedColor();
        bed(-2, -1, bed);
        bed(2, -1, bed);
        deco(-2, 1, 2, Blocks.CRAFTING_TABLE);
        deco(2, 1, 2, Blocks.BARREL);
        deco(0, 1, -2, Blocks.BOOKSHELF);
        deco(0, 2, -2, Blocks.TORCH);
        deco(0, 1, 0, rand.nextBoolean() ? Blocks.RED_CARPET : Blocks.LIGHT_BLUE_CARPET);
    }

    private void longhouse() {
        shell(4, 3, 3, s.wall, randomBase());
        for (int x = -3; x <= 3; x += 6) {
            window(x, 2, 3);
            window(x, 2, -3);
        }
        window(4, 2, 0);
        window(-4, 2, 0);
        frontDoor(3);
        Block bed = bedColor();
        bed(-3, -1, bed);
        bed(-1, -1, bed);
        bed(3, -1, bed);
        deco(1, 1, -2, Blocks.CRAFTING_TABLE);
        deco(1, 2, -2, Blocks.TORCH);
        deco(3, 1, 2, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.NORTH));
        deco(-3, 1, 2, Blocks.BARREL);
        deco(-3, 2, 2, Blocks.TORCH);
    }

    private void storehouse() {
        shell(4, 3, 3, s.wall, Blocks.COBBLESTONE);
        window(4, 2, 0);
        window(-4, 2, 0);
        frontDoor(3);
        for (int x = -3; x <= 3; x++) {
            if (x != 0) {
                deco(x, 1, -2, Blocks.BARREL);
                if (rand.nextInt(3) > 0) deco(x, 2, -2, Blocks.BARREL);
            }
        }
        deco(0, 1, -2, Blocks.CRAFTING_TABLE);
        deco(0, 2, -2, Blocks.TORCH);
        deco(3, 1, 2, Blocks.HAY_BLOCK);
        deco(-3, 1, 2, Blocks.HAY_BLOCK);
        deco(-3, 2, 2, Blocks.TORCH);
    }

    private void smithy() {
        shell(4, 3, 3, Blocks.STONE_BRICKS, Blocks.COBBLESTONE);
        window(4, 2, 0);
        window(-4, 2, 0);
        window(3, 2, 3);
        window(-3, 2, 3);
        frontDoor(3);
        for (int x = -3; x <= -1; x++) {
            deco(x, 1, -2, (x == -2 ? Blocks.BLAST_FURNACE : Blocks.FURNACE).defaultBlockState()
                    .setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH));
        }
        deco(1, 1, -2, Blocks.SMITHING_TABLE);
        deco(2, 1, -2, Blocks.BARREL);
        deco(2, 2, -2, Blocks.TORCH);
        deco(2, 1, 1, Blocks.ANVIL);
        deco(-3, 1, 2, Blocks.GRINDSTONE);
    }

    private void library() {
        shell(4, 3, 4, s.wall, Blocks.STONE_BRICKS);
        window(4, 2, 0);
        window(-4, 2, 0);
        window(3, 2, 3);
        window(-3, 2, 3);
        frontDoor(3);
        for (int x = -3; x <= 3; x++) {
            for (int y = 1; y <= 3; y++) {
                deco(x, y, -2, Blocks.BOOKSHELF);
            }
        }
        deco(0, 1, 0, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.SOUTH));
        deco(3, 1, 0, Blocks.CARTOGRAPHY_TABLE);
        deco(3, 2, 0, Blocks.TORCH);
        deco(-3, 1, 0, Blocks.BOOKSHELF);
        deco(-3, 2, 0, Blocks.TORCH);
    }

    private void hall() {
        shell(5, 4, 5, s.wall, Blocks.STONE_BRICKS);
        for (int x = -4; x <= 4; x += 2) {
            if (x == 0) continue;
            for (int y = 2; y <= 3; y++) {
                window(x, y, 4);
                window(x, y, -4);
            }
        }
        window(5, 2, 0);
        window(5, 3, 0);
        window(-5, 2, 0);
        window(-5, 3, 0);
        frontDoor(4);
        for (int z = -3; z <= 3; z++) {
            deco(0, 1, z, Blocks.RED_CARPET);
        }
        for (int x = -3; x <= 3; x += 6) {
            for (int z = -1; z <= 1; z++) {
                set(x, 1, z, s.fence);
                deco(x, 2, z, z == 0 ? Blocks.TORCH.defaultBlockState() : Blocks.WHITE_CARPET.defaultBlockState());
            }
        }
        deco(0, 1, -3, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.SOUTH));
        deco(2, 1, -3, Blocks.BELL);
        wallTorch(-1, 3, -3, Direction.SOUTH);
        wallTorch(1, 3, -3, Direction.SOUTH);
    }

    /** Open stalls under a striped roof. */
    private void market() {
        clear(4, 4, 6);
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                if (Math.abs(x) == 4 && Math.abs(z) == 4) continue;
                set(x, 0, z, rand.nextInt(4) == 0 ? Blocks.COBBLESTONE : Blocks.STONE_BRICKS);
            }
        }
        for (int sx = -1; sx <= 1; sx += 2) {
            Block wool = sx < 0 ? Blocks.RED_WOOL : Blocks.BLUE_WOOL;
            for (int z = -2; z <= 2; z += 4) {
                for (int y = 1; y <= 3; y++) {
                    set(sx * 3, y, z, s.fence);
                    set(sx, y, z, s.fence);
                }
            }
            for (int x = 1; x <= 3; x++) {
                for (int z = -2; z <= 2; z++) set(sx * x, 4, z, Math.floorMod(z, 2) == 0 ? wool : Blocks.WHITE_WOOL);
            }
            deco(sx * 2, 1, -1, Blocks.BARREL);
            deco(sx * 2, 1, 0, sx < 0 ? Blocks.HAY_BLOCK : Blocks.BARREL);
            deco(sx * 2, 1, 1, sx < 0 ? Blocks.PUMPKIN : Blocks.CARTOGRAPHY_TABLE);
            deco(sx * 2, 2, 0, Blocks.TORCH);
        }
    }

    private void tavern() {
        shell(4, 3, 4, s.wall, Blocks.STONE_BRICKS);
        for (int x = -3; x <= 3; x += 6) window(x, 2, 3);
        window(4, 2, 0);
        window(-4, 2, 0);
        frontDoor(3);
        for (int x = -3; x <= 1; x++) deco(x, 1, -1, x == 1 ? s.fence.defaultBlockState() : s.floor.defaultBlockState());
        for (int x = -3; x <= 0; x += 3) deco(x, 1, -2, Blocks.BARREL);
        deco(-1, 1, -2, Blocks.BREWING_STAND);
        deco(-2, 2, -1, Blocks.TORCH);
        for (int sx = -3; sx <= 3; sx += 6) {
            deco(sx, 1, 1, s.fence);
            deco(sx, 2, 1, sx < 0 ? Blocks.TORCH : Blocks.WHITE_CARPET);
            deco(sx, 1, 2, s.stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
        }
        deco(3, 1, -2, Blocks.SMOKER.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH));
        deco(2, 1, -2, Blocks.NOTE_BLOCK);
    }

    private void barracks() {
        shell(4, 3, 4, Blocks.STONE_BRICKS, Blocks.COBBLESTONE);
        window(4, 2, 0);
        window(-4, 2, 0);
        window(0, 3, -3);
        frontDoor(3);
        for (int x = -3; x <= 3; x += 6) {
            deco(x, 3, 4, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.SOUTH));
            deco(x, 1, -2, Blocks.BARREL);
            deco(x, 2, -2, Blocks.TORCH);
            deco(x, 1, 1, Blocks.HAY_BLOCK);
            deco(x, 2, 1, Blocks.TARGET);
        }
        deco(-1, 1, -2, Blocks.FLETCHING_TABLE);
        deco(0, 1, -2, Blocks.SMITHING_TABLE);
        deco(1, 1, -2, Blocks.GRINDSTONE);
    }

    private void watchtower() {
        clear(3, 3, 12);
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                set(x, 0, z, Blocks.COBBLESTONE);
                for (int y = 1; y <= 7 && edge; y++) {
                    set(x, y, z, corner ? s.log : rand.nextInt(4) == 0 ? Blocks.MOSSY_COBBLESTONE : Blocks.COBBLESTONE);
                }
            }
        }
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                set(x, 8, z, s.floor);
                if (Math.abs(x) == 3 || Math.abs(z) == 3) set(x, 9, z, s.fence);
            }
        }
        remove(0, 8, -1);
        window(2, 4, 0);
        window(-2, 4, 0);
        door(0, 2);
        wallTorch(1, 2, 3, Direction.SOUTH);
        for (int y = 1; y <= 8; y++) {
            // The top rung hangs on the platform block behind it.
            deco(0, y, -1, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH));
        }
        for (int x = -3; x <= 3; x += 6) {
            for (int z = -3; z <= 3; z += 6) {
                deco(x, 10, z, Blocks.TORCH);
            }
        }
    }

    private void well() {
        clear(2, 2, 5);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                boolean middle = x == 0 && z == 0;
                boolean corner = x != 0 && z != 0;
                set(x, -1, z, Blocks.COBBLESTONE);
                if (!middle) {
                    set(x, 0, z, Blocks.COBBLESTONE);
                    set(x, 1, z, Blocks.COBBLESTONE);
                }
                if (corner) {
                    set(x, 2, z, s.fence);
                    set(x, 3, z, s.fence);
                }
                set(x, 4, z, middle ? s.floor : s.slab);
            }
        }
        deco(0, 0, 0, Blocks.WATER);
        deco(0, 5, 0, Blocks.TORCH);
    }

    private void farm() {
        clear(4, 4, 3);
        Block[] crops = {Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS};
        Block a = Blocks.WHEAT, b = crops[rand.nextInt(crops.length)];
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                boolean edge = Math.abs(x) == 4 || Math.abs(z) == 4;
                if (edge) {
                    set(x, 0, z, Math.abs(z) == 4 ? beam(Direction.Axis.X) : beam(Direction.Axis.Z));
                } else if (x != 0 || z != 0) {
                    set(x, 0, z, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
                    deco(x, 1, z, x < 0 ? a : b);
                }
            }
        }
        // Water goes in before the crops so nothing dries out.
        Map<BlockPos, Cell> planted = new LinkedHashMap<>(decor);
        decor.clear();
        deco(0, 0, 0, Blocks.WATER);
        decor.putAll(planted);
        for (int x = -4; x <= 4; x += 8) {
            for (int z = -4; z <= 4; z += 8) {
                deco(x, 1, z, s.fence);
                deco(x, 2, z, Blocks.TORCH);
            }
        }
    }

    private void plaza() {
        clear(3, 3, 6);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                if (Math.abs(x) == 3 && Math.abs(z) == 3) continue;
                boolean middle = x == 0 && z == 0;
                set(x, 0, z, middle || rand.nextInt(3) == 0 ? Blocks.COBBLESTONE : Blocks.GRAVEL);
            }
        }
        deco(0, 1, 0, Blocks.CAMPFIRE);
        deco(-2, 1, 0, beam(Direction.Axis.Z));
        deco(2, 1, 0, beam(Direction.Axis.Z));
        for (int x = -2; x <= 2; x += 4) {
            deco(x, 1, -2, s.fence);
            deco(x, 2, -2, Blocks.LANTERN);
        }
    }

    private void mine() {
        clear(2, 2, 4);
        for (int x = -2; x <= 2; x++) {
            for (int z = -1; z <= 2; z++) {
                // Costs no stone: a village without a mine has no way to get any.
                set(x, 0, z, Blocks.COARSE_DIRT);
            }
            set(x, 4, -1, beam(Direction.Axis.X));
        }
        for (int y = 1; y <= 3; y++) {
            set(-2, y, -1, s.log);
            set(2, y, -1, s.log);
        }
        wallTorch(-2, 3, 0, Direction.SOUTH);
        wallTorch(2, 3, 0, Direction.SOUTH);
    }

    // ---- cost ----

    /** Planks needed for this block. */
    public static int woodCost(BlockState state) {
        return state.is(BlockTags.MINEABLE_WITH_AXE) ? 1 : 0;
    }

    /** Cobblestone needed for this block. */
    public static int stoneCost(BlockState state) {
        return state.is(BlockTags.MINEABLE_WITH_PICKAXE) ? 1 : 0;
    }
}
