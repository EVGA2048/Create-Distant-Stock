package dev.distantstock.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.block.NixieClockBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import dev.distantstock.block.NixieClockBlock;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import org.joml.Matrix4f;
import java.nio.file.Path;

/** Draw the baked clock and its block-entity display in the same framebuffer to catch glass depth regressions. */
public final class NixieClockRenderSmoke {
    public static void check() throws Exception {
        var mc = Minecraft.getInstance();
        var target = new TextureTarget(1200, 400, true, Minecraft.ON_OSX);
        var view = RenderSystem.getModelViewStack();
        int lightId = RenderSystem.getShaderTexture(2);
        RenderSystem.backupProjectionMatrix();
        view.pushMatrix();
        var white = new NativeImage(16, 16, false);
        white.fillRect(0, 0, 16, 16, -1);
        try (var light = new DynamicTexture(white); var memory = new ByteBufferBuilder(262144)) {
            view.identity().translate(0, 0, -2000);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, 1200, 400, 0, 1000, 3000), VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            Lighting.setupFor3DItems();
            RenderSystem.setShaderTexture(2, light.getId());
            try (var dark = draw(mc, target, memory, false); var lit = draw(mc, target, memory, true)) {
                // Each front-facing tube must gain visible filament pixels with the display on.
                for (int centre : new int[]{86, 158, 252, 323}) {
                    int changed = 0;
                    for (int y = 112; y < 202; y++) {
                        for (int x = centre - 26; x < centre + 26; x++) {
                            if (dark.getPixelRGBA(x, y) != lit.getPixelRGBA(x, y)) changed++;
                        }
                    }
                    if (changed < 120) throw new AssertionError("Clock filament hidden at x=" + centre);
                }
                // The sample should replace the skin of the case, even away from the mode lamp.
                if (dark.getPixelRGBA(862, 270) == lit.getPixelRGBA(862, 270)) {
                    throw new AssertionError("Copycat clock did not render the sampled block");
                }
                lit.writeToFile(Path.of("nixie-clock.png"));
            }
            try (var preview = copycatComparison(mc, target, memory)) {
                preview.writeToFile(Path.of("copycat-clock.png"));
            }
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
            RenderSystem.setShaderTexture(2, lightId);
            target.destroyBuffers();
            mc.getMainRenderTarget().bindWrite(true);
        }
    }

    private static NativeImage copycatComparison(Minecraft mc, TextureTarget target, ByteBufferBuilder memory) {
        target.setClearColor(.18f, .20f, .20f, 1);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        var buffers = MultiBufferSource.immediate(memory);
        var state = ModBlocks.COPYCAT_NIXIE_CLOCK.get().defaultBlockState();
        var clock = new NixieClockBlockEntity(BlockPos.ZERO, state);
        var pose = new PoseStack();
        pose.translate(208, 194, 0);
        pose.scale(262, -262, 262);
        pose.mulPose(Axis.XP.rotationDegrees(30));
        pose.mulPose(Axis.YP.rotationDegrees(155));
        pose.translate(0, .40625f, 0);
        mc.getItemRenderer().renderStatic(new ItemStack(BuiltInRegistries.ITEM.get(NixieClockBlock.COPYCAT_PANEL)),
                ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buffers, null, 0);
        buffers.endBatch();
        pose = new PoseStack();
        pose.translate(603, 202, 0);
        pose.scale(332, -332, 332);
        pose.mulPose(Axis.XP.rotationDegrees(24));
        pose.mulPose(Axis.YP.rotationDegrees(155));
        pose.translate(-.5, -.5, -.75);
        mc.getBlockRenderer().renderSingleBlock(state, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        NixieClockRenderer.renderDisplay(clock, "18:32", pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        buffers.endBatch();
        pose = new PoseStack();
        pose.translate(973, 212, 0);
        pose.scale(312, -312, 312);
        mc.getItemRenderer().renderStatic(new ItemStack(ModBlocks.COPYCAT_NIXIE_CLOCK.get()), ItemDisplayContext.GUI,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buffers, null, 0);
        buffers.endBatch();
        return Screenshot.takeScreenshot(target);
    }

    private static NativeImage draw(Minecraft mc, TextureTarget target, ByteBufferBuilder memory, boolean lit) {
        target.setClearColor(.18f, .20f, .20f, 1);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        var buffers = MultiBufferSource.immediate(memory);
        var variants = java.util.List.of(ModBlocks.ANDESITE_NIXIE_CLOCK.get(), ModBlocks.NIXIE_CLOCK.get(),
                ModBlocks.COPYCAT_NIXIE_CLOCK.get());
        for (int i = 0; i < variants.size(); i++) {
            var pose = new PoseStack();
            pose.translate(205 + i * 392, 202, 0);
            pose.scale(345, -345, 345);
            pose.mulPose(Axis.XP.rotationDegrees(i == 0 ? 4 : 14));
            pose.mulPose(Axis.YP.rotationDegrees(i == 0 ? 180 : 151));
            pose.translate(-.5, -.5, -.75);
            var state = variants.get(i).defaultBlockState();
            var clock = new NixieClockBlockEntity(BlockPos.ZERO, state);
            if (i == 1) {
                clock.setColor(DyeColor.CYAN);
                clock.setTwentyFourHour(false);
            }
            if (i == 2 && lit) clock.setCasingMaterial(Blocks.OXIDIZED_COPPER.defaultBlockState());
            mc.getBlockRenderer().renderSingleBlock(state, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            String text = clock.twentyFourHour() ? "18:32" : "6:32";
            NixieClockRenderer.renderDisplay(clock, lit ? text : "", pose, buffers,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            buffers.endBatch();
        }
        return Screenshot.takeScreenshot(target);
    }
}
