package dev.distantstock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.foundation.utility.DyeHelper;
import com.simibubi.create.AllPartialModels;
import dev.distantstock.block.NixieClockBlock;
import dev.distantstock.block.NixieClockBlockEntity;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;

/** Four glass digit tubes with a separate separator mounted on the centre post. */
public final class NixieClockRenderer implements BlockEntityRenderer<NixieClockBlockEntity> {
    // Model pixels, from left to right when looking at the north face.
    private static final float[] CENTRES = {13.5f, 10.2f, 8f, 5.8f, 2.5f};
    private static final String[] GLYPHS = "0123456789:".split("");

    public NixieClockRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(NixieClockBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (be.getLevel() == null) return;
        renderDisplay(be.getBlockState(), be.displayText(), be.color(), be.twentyFourHour(),
                pose, buffers, packedOverlay);
    }

    static void renderDisplay(BlockState state, String text, DyeColor color, boolean twentyFourHour,
                              PoseStack pose, MultiBufferSource buffers, int overlay) {
        Direction facing = state.getValue(NixieClockBlock.FACING);
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        pose.translate(-.5, -.5, -.5);

        // Right alignment leaves the first tube dark for a one-digit hour.
        Font font = Minecraft.getInstance().font;
        var colours = DyeHelper.getDyeColors(color);
        int first = CENTRES.length - text.length();
        for (int i = 0; i < text.length(); i++) {
            boolean separator = text.charAt(i) == ':';
            float scale = separator ? .020f : .025f;
            pose.pushPose();
            pose.translate(CENTRES[first + i] / 16f, 10.1f / 16f, (separator ? 10.20f : 9.46f) / 16f);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(scale, -scale, scale);
            String glyph = GLYPHS[text.charAt(i) - '0'];
            float x = -(font.width(glyph) - 1) / 2f;
            font.drawInBatch(glyph, x + .5f, -3.5f, colours.getSecond(), false,
                    pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            pose.translate(0, 0, .04f);
            font.drawInBatch(glyph, x, -4f, colours.getFirst(), false,
                    pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        // Create's Factory Gauge bulb occupies (0,1,6)..(2,3,8) in model pixels.
        // Seat the same bulb in the clock bezel, with just its lens above the front face.
        pose.translate(7.25f / 16f, 3.3125f / 16f, 3f / 16f);
        pose.scale(.75f, .75f, .75f);
        CachedBuffers.partial(twentyFourHour ? AllPartialModels.FACTORY_PANEL_RED_LIGHT
                        : AllPartialModels.FACTORY_PANEL_LIGHT, state)
                .light(LightTexture.FULL_BRIGHT).overlay(overlay)
                .renderInto(pose, buffers.getBuffer(RenderType.translucent()));
        pose.popPose();
    }

    @Override public int getViewDistance() { return 64; }
}
