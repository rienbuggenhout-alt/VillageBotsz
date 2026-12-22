package com.villagebots.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.villagebots.bot.BotEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Draws bots with the nine default player skins and shows what they say above their heads. */
public class BotRenderer extends HumanoidMobRenderer<BotEntity, PlayerModel<BotEntity>> {
    private static final String[] NAMES = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};
    private static final ResourceLocation[] SKINS = new ResourceLocation[NAMES.length];

    static {
        for (int i = 0; i < NAMES.length; i++) {
            SKINS[i] = new ResourceLocation("minecraft", "textures/entity/player/wide/" + NAMES[i] + ".png");
        }
    }

    public BotRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<BotEntity>(ctx.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<BotEntity>(ctx.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                ctx.getModelManager()));
    }

    @Override
    public ResourceLocation getTextureLocation(BotEntity bot) {
        return SKINS[Math.floorMod(bot.skin(), SKINS.length)];
    }

    @Override
    public void render(BotEntity bot, float yaw, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(bot, yaw, partialTicks, pose, buffers, light);
        String speech = bot.speech();
        if (speech.isEmpty() || entityRenderDispatcher.distanceToSqr(bot) > 32 * 32) return;
        List<String> lines = wrap(speech, 34);
        for (int i = 0; i < lines.size(); i++) {
            pose.pushPose();
            pose.translate(0, 0.27 * (lines.size() - i), 0);
            renderNameTag(bot, Component.literal(lines.get(i)), pose, buffers, light);
            pose.popPose();
        }
    }

    private static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        lines.add(line.toString());
        return lines;
    }
}
