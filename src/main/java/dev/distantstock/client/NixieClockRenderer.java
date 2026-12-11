package dev.distantstock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.decoration.copycat.CopycatModel;
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import com.simibubi.create.foundation.utility.DyeHelper;
import dev.distantstock.DistantStock;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.block.NixieClockBlock;
import dev.distantstock.block.NixieClockBlockEntity;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Four glass digit tubes with a separate separator mounted on the centre post. */
public final class NixieClockRenderer implements BlockEntityRenderer<NixieClockBlockEntity> {
    // Model pixels, from left to right when looking at the north face.
    private static final float[] CENTRES = {13.5f, 10.2f, 8f, 5.8f, 2.5f};
    private static final String[] GLYPHS = "0123456789:".split("");

    private static final PartialModel EMPTY_CASE = PartialModel.of(ResourceLocation.fromNamespaceAndPath(
            DistantStock.MODID, "block/clock/copycat_casing"));

    public static void registerModels() {
        // Initialise the same unskinned panel used by the inventory model before model baking.
    }

    public NixieClockRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(NixieClockBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (be.getLevel() == null) return;
        renderDisplay(be, be.displayText(), pose, buffers, packedLight, packedOverlay);
    }

    static void renderDisplay(NixieClockBlockEntity clock, String text, PoseStack pose,
                              MultiBufferSource buffers, int light, int overlay) {
        BlockState state = clock.getBlockState();
        Direction facing = state.getValue(NixieClockBlock.FACING);
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        pose.translate(-.5, -.5, -.5);

        if (state.is(ModBlocks.COPYCAT_NIXIE_CLOCK.get())) renderCopycatCase(clock, pose, buffers, light, overlay);
        // Right alignment leaves the first tube dark for a one-digit hour.
        Font font = Minecraft.getInstance().font;
        var colours = DyeHelper.getDyeColors(clock.color());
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
        CachedBuffers.partial(clock.twentyFourHour() ? AllPartialModels.FACTORY_PANEL_RED_LIGHT
                        : AllPartialModels.FACTORY_PANEL_LIGHT, state)
                .light(LightTexture.FULL_BRIGHT).overlay(overlay)
                .renderInto(pose, buffers.getBuffer(RenderType.translucent()));
        pose.popPose();
    }

    private static void renderCopycatCase(NixieClockBlockEntity clock, PoseStack pose, MultiBufferSource buffers,
                                          int light, int overlay) {
        var material = clock.casingMaterial();
        if (material.isAir()) {
            CachedBuffers.partial(EMPTY_CASE, clock.getBlockState())
                    .light(light).overlay(overlay)
                    .renderInto(pose, buffers.getBuffer(RenderType.cutout()));
            return;
        }
        var mc = Minecraft.getInstance();
        var renderer = mc.getBlockRenderer();
        var panel = BuiltInRegistries.BLOCK.get(NixieClockBlock.COPYCAT_PANEL).defaultBlockState()
                .setValue(CopycatPanelBlock.FACING, Direction.UP);
        var data = ModelData.builder().with(CopycatModel.MATERIAL_PROPERTY, material).build();
        var model = renderer.getBlockModel(panel);
        int tint = mc.getBlockColors().getColor(material, clock.getLevel(), clock.getLevel() == null ? null : clock.getBlockPos(), 0);
        pose.pushPose();
        pose.translate(0, 3.5f / 16f, 8f / 16f);
        // Create's upward-facing panel occupies the bottom three model pixels.
        pose.scale(1, 2.75f / 3f, 7.5f / 16f);
        for (var layer : renderer.getBlockModel(material).getRenderTypes(material, RandomSource.create(42), ModelData.EMPTY)) {
            renderer.getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer, false)),
                    panel, model, ((tint >> 16) & 255) / 255f, ((tint >> 8) & 255) / 255f, (tint & 255) / 255f,
                    light, overlay, data, layer);
        }
        pose.popPose();
    }

    @Override public int getViewDistance() { return 64; }
}
