package dev.distantstock.client;

import dev.distantstock.DistantStock;
import dev.distantstock.block.ModBlockEntities;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.fluid.ModFluids;
import dev.distantstock.client.ponder.DistantStockPonderPlugin;
import dev.distantstock.item.ManualItem;
import dev.distantstock.item.ModItems;
import dev.distantstock.menu.ModMenus;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.logistics.packager.PackagerRenderer;
import com.simibubi.create.content.logistics.packager.PackagerVisual;
import com.simibubi.create.content.logistics.packagePort.frogport.FrogportRenderer;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.createmod.ponder.foundation.PonderIndex;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;

public final class ClientSetup {
    @EventBusSubscriber(modid = DistantStock.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Screens {
        @SubscribeEvent
        public static void goggles(FMLClientSetupEvent e) {
            // Goggles are a presentation feature. Register this only on the physical client so the
            // helmet cannot become a server-side behavioural predicate for unrelated Create addons.
            e.enqueueWork(() -> com.simibubi.create.content.equipment.goggles.GogglesItem
                    .addIsWearingPredicate(player -> player.getItemBySlot(EquipmentSlot.HEAD)
                            .is(ModItems.ETHER_CASING_HELMET.get())));
        }

        /**
         * Equipment lore, written the way Create writes its own.
         *
         * <p>{@code ItemDescription} reads {@code <item>.tooltip.summary} for the line that always
         * shows, and {@code condition}/{@code behaviour} pairs for the rest, which the player unfolds
         * by holding Shift -- the same shape, palette and {@code _highlight_} markup as Create's
         * diving gear and the equipment of every addon. Registering through
         * {@code TooltipModifier.REGISTRY} is how the addons that do not build their items with
         * CreateRegistrate hook it in.
         *
         * <p>Two things to know before adding a line. Every description line goes through
         * {@code I18n.get}, which is {@code String.format} in a try/catch: a lone {@code %} renders
         * the whole line as "Format error: ...", so a literal percent has to be written {@code %%}.
         * And this has to happen here rather than at item registration, because a description asks
         * the language manager for its lines and that is a client object.
         */
        @SubscribeEvent
        public static void lore(FMLClientSetupEvent e) {
            e.enqueueWork(() -> {
                for (var item : List.of(
                        // The suit.
                        ModItems.ETHER_CASING_HELMET.get(),
                        ModItems.ETHER_CASING_CHESTPLATE.get(),
                        ModItems.ETHER_CASING_LEGGINGS.get(),
                        ModItems.ETHER_CASING_BOOTS.get(),
                        // The tanks, three sizes of one idea, described once.
                        ModItems.COPPER_FLUID_TANK.get(),
                        ModItems.STURDY_FLUID_TANK.get(),
                        ModItems.RESONANT_CANISTER.get(),
                        // The broadcast chain: a sender, a receiver, and a local terminal.
                        ModItems.NETWORK_BROADCASTER.get(),
                        ModItems.NETWORK_SPEAKER.get(),
                        ModItems.ANNOUNCER.get())) {
                    com.simibubi.create.foundation.item.TooltipModifier.REGISTRY.register(item,
                            new com.simibubi.create.foundation.item.ItemDescription.Modifier(item,
                                    net.createmod.catnip.lang.FontHelper.Palette.STANDARD_CREATE));
                }
            });
        }

        @SubscribeEvent
        public static void screens(RegisterMenuScreensEvent e) {
            e.register(ModMenus.REQUESTER.get(), RequesterScreen::new);
            e.register(ModMenus.LAMP_MONITOR.get(), LampMonitorScreen::new);
            e.register(ModMenus.CACHE_FROGPORT.get(), CacheFrogportScreen::new);
            e.register(ModMenus.DOCK.get(), DockScreen::new);
            e.register(ModMenus.REMOTE_REQUESTER.get(), RemoteRedstoneRequesterScreen::new);
        }

        /**
         * Create draws the packager hatch and tray from a Flywheel visual, and its renderer bails out
         * whenever Flywheel visualization is available. Our block entity type has no visual by default, so
         * the hatch never appeared; register Create's own visual for our type to get both back.
         */
        /**
         * The tanks are drawn, not baked.
         *
         * <p>Their icon shows the fluid that is actually in the stack, which is a per-stack
         * decision no baked model can make -- the old arrangement put a window-shaped mask in the
         * model and tinted it, and every fluid came out as the same flat blob in a different colour.
         * The models are {@code builtin/entity} (see {@code gen_fluid_tank_assets.py}) and the work
         * moves here, where {@code FluidTankItemRenderer} samples the fluid's own still texture
         * inside the window and lays the shell over it.
         *
         * <p>This is the same hook Create's own {@code SimpleCustomRenderer} uses. It only works on
         * the physical client, which is also the only place an item can be drawn at all.
         */
        @SubscribeEvent
        public static void tankRenderer(RegisterClientExtensionsEvent e) {
            e.registerItem(new IClientItemExtensions() {
                @Override
                public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    return FluidTankItemRenderer.instance();
                }
            }, ModItems.COPPER_FLUID_TANK.get(), ModItems.STURDY_FLUID_TANK.get(),
                    ModItems.RESONANT_CANISTER.get());
        }

        /**
         * Both fluids keep the palette they were authored with. The default water tint would
         * multiply the still texture by the biome colour and darken it.
         */
        @SubscribeEvent
        public static void fluidTextures(RegisterClientExtensionsEvent e) {
            e.registerFluidType(fluid("ether"), ModFluids.ETHER_TYPE.get());
            e.registerFluidType(fluid("molten_amethyst"), ModFluids.MOLTEN_AMETHYST_TYPE.get());
        }

        private static IClientFluidTypeExtensions fluid(String name) {
            return new IClientFluidTypeExtensions() {
                @Override
                public net.minecraft.resources.ResourceLocation getStillTexture() {
                    return ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "fluid/" + name + "_still");
                }

                @Override
                public net.minecraft.resources.ResourceLocation getFlowingTexture() {
                    return ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "fluid/" + name + "_flow");
                }

                @Override
                public int getTintColor() {
                    return 0xFFFFFFFF;
                }
            };
        }

        /**
         * Ether renders translucent; the melt stays solid.
         *
         * Vanilla decides a fluid's render layer from a table that only lists water, and everything
         * else falls through to {@code RenderType.solid()}, which ignores the texture's alpha. That
         * is why ether came out opaque on the ground no matter what the texture said. NeoForge adds
         * a setter for it. Lava is not in that table either, and solid is exactly what a melt wants,
         * so molten amethyst is deliberately left alone.
         */
        @SubscribeEvent
        public static void fluidRenderLayers(FMLClientSetupEvent e) {
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    ModFluids.ETHER.get(), net.minecraft.client.renderer.RenderType.translucent());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    ModFluids.ETHER_FLOW.get(), net.minecraft.client.renderer.RenderType.translucent());
        }

        @SubscribeEvent
        public static void visualizers(FMLClientSetupEvent e) {
            SignalPanelRenderer.registerModels();
            RemoteGaugeRenderer.registerModels();
            ResonatorRenderer.registerModels();
            TowerCoreRenderer.registerModels();
            WallSounderRenderer.registerModels();
            ClockIndicatorRenderer.registerModels();
            SpecialFrogportModels.init();
            // Create normally lets Flywheel's GlassPipeVisual replace the vanilla block-entity
            // renderer entirely. In this pack that visual stops submitting fluid instances, so the
            // pipe still transports fluid but appears empty. Disable the Flywheel visualizer only
            // for glass fluid pipes and let Create's own TransparentStraightPipeRenderer render
            // them instead. Keeping both active causes the two fluid surfaces to z-fight/flicker.
            @SuppressWarnings("unchecked")
            net.minecraft.world.level.block.entity.BlockEntityType<com.simibubi.create.content.fluids.pipes.StraightPipeBlockEntity>
                    glassPipeType = (net.minecraft.world.level.block.entity.BlockEntityType<com.simibubi.create.content.fluids.pipes.StraightPipeBlockEntity>)
                    (net.minecraft.world.level.block.entity.BlockEntityType<?>) net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE
                            .get(ResourceLocation.fromNamespaceAndPath("create", "glass_fluid_pipe"));
            dev.engine_room.flywheel.api.visualization.VisualizerRegistry.setVisualizer(glassPipeType, null);
            SimpleBlockEntityVisualizer.builder(ModBlockEntities.REMOTE_PACKAGER.get())
                    .factory((context, be, partialTick) -> new PackagerVisual<>(context, be, partialTick))
                    // The renderer still draws the packaged box outside the Flywheel check.
                    .neverSkipVanillaRender()
                    .apply();
            if (net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
                dev.distantstock.compat.fluidlogistics.FluidLogisticsClientCompat.registerPackagerVisual();
            }
            // Diagnostic/cache Frogports intentionally use Create's vanilla FrogportRenderer
            // rather than FrogportVisual. Their authored orange/green partial models are selected
            // by FrogportVisualTintMixin without multiplying colours over the cyan source texture.
        }


        /**
         * Hand the casing's model to Create's connected-texture wrapper.
         *
         * Create normally reaches this through its own registrate builder, and this mod does not use
         * registrate, so the same call is made by hand: a baking-result listener that swaps the model
         * behind every block state of the casing. The sheet size lives in the CT type and the layout
         * is Create's own 16x16 grid, so there is nothing to override on the shift itself.
         *
         * <p>Registering the CT type is deliberately <em>not</em> done here. This method runs on
         * every bake, F3+T included, and Create's registry throws on a duplicate id; the type
         * registers itself once from its own static initialiser instead. Anything added to this
         * listener has to survive being run again, because that is exactly what a resource reload
         * does to it.
         */
        @SubscribeEvent
        public static void connectedTextures(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult e) {
            com.simibubi.create.foundation.model.ModelSwapper.swapModels(e.getModels(),
                    com.simibubi.create.foundation.model.ModelSwapper.getAllBlockStateModelLocations(
                            ModBlocks.TOWER_CASING.get()),
                    model -> new com.simibubi.create.foundation.block.connected.CTModel(
                            model, new TowerCasingCTBehaviour()));
        }

        @SubscribeEvent
        public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
            e.registerBlockEntityRenderer(ModBlockEntities.REMOTE_GAUGE.get(),
                    RemoteGaugeRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.GAUGE.get(), GaugeFlapRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.REMOTE_PACKAGER.get(), PackagerRenderer::new);
            if (net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
                dev.distantstock.compat.fluidlogistics.FluidLogisticsClientCompat.registerPackagerRenderer(e);
            }
            e.registerBlockEntityRenderer(ModBlockEntities.DOCK.get(), DockParcelRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.DIAGNOSTIC_FROGPORT.get(), FrogportRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.CACHE_FROGPORT.get(), FrogportRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.SIGNAL_PANEL.get(), SignalPanelRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.ETHER_RESONATOR.get(), ResonatorRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.WALL_SOUNDER.get(), WallSounderRenderer::new);
            // The monitor's face is a flap display, and this is Create's renderer for one: the
            // glyphs, the flip animation and the light they are drawn in all come from it. Nothing
            // of ours is involved, which is the point — a board that looks like a display board
            // because it is one.
            e.registerBlockEntityRenderer(ModBlockEntities.MONITOR.get(),
                    MonitorFlapRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.LOGGER.get(), LoggerRenderer::new);
            e.registerBlockEntityRenderer(ModBlockEntities.NIXIE_CLOCK.get(), NixieClockRenderer::new);
            // 底座里的以太。四个观察窗是模型的一部分，液面是这里画的 —— 机壳通上红石变成窗户
            // 之后才看得见，所以它平时不占任何画面。
            e.registerBlockEntityRenderer(ModBlockEntities.TOWER_CORE.get(), TowerCoreRenderer::new);
        }

        @SubscribeEvent
        public static void addLayers(EntityRenderersEvent.AddLayers e) {
            var models = e.getEntityModels();
            var wingModel = new net.minecraft.client.model.ElytraModel<>(
                    models.bakeLayer(net.minecraft.client.model.geom.ModelLayers.ELYTRA));
            for (var skin : e.getSkins()) {
                var renderer = e.getSkin(skin);
                if (renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer living) {
                    living.addLayer(new EtherWingLayer(living, wingModel));
                }
            }
        }

        @SubscribeEvent
        public static void ponder(FMLClientSetupEvent e) {
            PonderIndex.addPlugin(new DistantStockPonderPlugin());
            // Create's package entity renders from this item -> partial-model
            // map when Flywheel visualization is active.
            ResourceLocation remoteId = BuiltInRegistries.ITEM.getKey(ModItems.REMOTE_PACKAGE.get());
            AllPartialModels.PACKAGES.put(remoteId,
                    PartialModel.of(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                            "item/remote_package_12x12")));
            AllPartialModels.PACKAGE_RIGGING.put(remoteId,
                    PartialModel.of(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                            "item/remote_package_rigging_12x12")));
            ResourceLocation pingId = BuiltInRegistries.ITEM.getKey(ModItems.PING_PACKAGE.get());
            AllPartialModels.PACKAGES.put(pingId,
                    PartialModel.of(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                            "item/ping_package_12x12")));
            AllPartialModels.PACKAGE_RIGGING.put(pingId,
                    PartialModel.of(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                            "item/ping_package_rigging_12x12")));
            if (net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
                dev.distantstock.compat.fluidlogistics.FluidLogisticsClientCompat.registerModels();
            }
        }
    }

    @EventBusSubscriber(modid = DistantStock.MODID, value = Dist.CLIENT)
    public static final class Manual {
        @SubscribeEvent
        public static void lampConnection(PlayerInteractEvent.RightClickBlock e) {
            if (!e.getLevel().isClientSide) return;
            if (!(e.getLevel().getBlockEntity(e.getPos()) instanceof dev.distantstock.block.SignalPanelBlockEntity be)) return;
            var slot = com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.getTargetedSlot(
                    e.getPos(), be.getBlockState(), e.getHitVec().getLocation());
            if (!be.isLamp(slot) || !e.getItemStack().isEmpty()) return;
            // Lamps intentionally bypass value settings, so route connection clicks explicitly.
            if (com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionHandler.panelClicked(
                    e.getLevel(), e.getEntity(), be.panels.get(slot))) {
                e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                e.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void use(PlayerInteractEvent.RightClickItem e) {
            if (!e.getLevel().isClientSide) {
                return;
            }
            if (!(e.getItemStack().getItem() instanceof ManualItem)) {
                return;
            }
            Minecraft.getInstance().setScreen(new ManualScreen());
        }
    }

    private ClientSetup() {
    }
}
