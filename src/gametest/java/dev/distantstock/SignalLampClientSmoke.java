package dev.distantstock;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionHandler;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.item.ModItems;
import dev.distantstock.client.RemoteGaugeRenderer;
import dev.distantstock.client.ResonatorRenderer;
import dev.distantstock.client.SignalPanelRenderer;
import dev.distantstock.client.WallSounderRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Opt-in client smoke test: bake real assets and load client mixins, then close without opening a save. */
@EventBusSubscriber(modid = DistantStock.MODID, value = Dist.CLIENT)
public final class SignalLampClientSmoke {
    private static boolean done;
    /** Non-null while the second phase waits for the resource reload it asked for. */
    private static CompletableFuture<Void> reload;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("distantstock.clientSmoke")) return;
        if (reload != null) {
            if (!reload.isDone()) return;
            reload = null;
            var mc = Minecraft.getInstance();
            try {
                assertCasingUsesConnectedTextures(mc);
                LogUtils.getLogger().info(
                        "DISTANTSTOCK_CASING_CT_AFTER_RELOAD_OK: 机壳重载资源之后仍然是连接纹理模型");
                checkFluidTankArt(mc);
                LogUtils.getLogger().info(
                        "DISTANTSTOCK_FLUID_TANK_AFTER_RELOAD_OK: 流体罐重载资源之后模型与染色照旧");
                checkLore();
                checkSuitRenderType();
                SuitSkinRenderSmoke.check();
            } catch (Throwable failure) {
                LogUtils.getLogger().error("DISTANTSTOCK_CLIENT_SMOKE_FAILED", failure);
            } finally {
                mc.stop();
            }
            return;
        }
        if (!Boolean.getBoolean("distantstock.clientSmoke") || done) return;
        var mc = Minecraft.getInstance();
        if (mc.getOverlay() != null || mc.screen == null || mc.getModelManager().getMissingModel() == null) return;
        done = true;
        try {
            if (Arrays.stream(FactoryPanelConnectionHandler.class.getDeclaredMethods())
                    .noneMatch(m -> m.getName().contains("distantstock$lampOutput"))) {
                throw new AssertionError("Client lamp connection mixin was not applied");
            }
            if (Arrays.stream(com.simibubi.create.content.logistics.packagePort.frogport.FrogportRenderer.class.getDeclaredMethods())
                    .noneMatch(m -> m.getName().contains("distantstock$replacePart"))) {
                throw new AssertionError("Special Frogport authored-model renderer mixin was not applied");
            }
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_SPECIAL_FROGPORT_RENDERER_OK: authored partial-model swap applied");

            var chainMethods = Arrays.stream(
                    com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorInteractionHandler.class
                            .getDeclaredMethods()).map(java.lang.reflect.Method::getName).toList();
            if (chainMethods.stream().noneMatch(n -> n.contains("distantstock$specialFrogportActivatesChainSelection"))
                    || chainMethods.stream().noneMatch(n -> n.contains("distantstock$specialFrogportCreatesTarget"))) {
                throw new AssertionError("Special Frogport chain-selection mixin was not applied");
            }
            if (Arrays.stream(com.simibubi.create.content.logistics.packagePort.PackagePortTargetSelectionHandler.class
                            .getDeclaredMethods())
                    .noneMatch(m -> m.getName().contains("distantstock$keepSpecialFrogportTargeting"))) {
                throw new AssertionError("Special Frogport target-preview mixin was not applied");
            }
            var untunedDiagnostic = new net.minecraft.world.item.ItemStack(ModItems.DIAGNOSTIC_FROGPORT.get());
            var untunedId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                    dev.distantstock.client.SpecialFrogportSelection.normalizeForCreateCheck(untunedDiagnostic).getItem());
            if (!ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "diagnostic_frogport").equals(untunedId)) {
                throw new AssertionError("Untuned diagnostic Frogport incorrectly entered chain targeting: " + untunedId);
            }

            dev.distantstock.item.RequesterData.setFreq(untunedDiagnostic, java.util.UUID.randomUUID());
            for (var stack : java.util.List.of(
                    untunedDiagnostic,
                    new net.minecraft.world.item.ItemStack(ModItems.CACHE_FROGPORT.get()))) {
                var normalized = dev.distantstock.client.SpecialFrogportSelection.normalizeForCreateCheck(stack);
                var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(normalized.getItem());
                if (!ResourceLocation.fromNamespaceAndPath("create", "package_frogport").equals(id)) {
                    throw new AssertionError("Configured special Frogport did not normalize for Create chain selection: " + id);
                }
            }
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_SPECIAL_FROGPORT_SELECTION_OK: tuned diagnostic/cache Frogports participate in Create chain targeting");

            // Dynamic sounder glow must use the inverse Catnip Y convention. North/south hide a
            // sign error (0/180 are their own opposites), so explicitly pin the east/west cases.
            float eps = 0.0001f;
            if (Math.abs(WallSounderRenderer.rotationRadians(Direction.NORTH)) > eps
                    || Math.abs(WallSounderRenderer.rotationRadians(Direction.SOUTH) - (float) Math.PI) > eps
                    || Math.abs(WallSounderRenderer.rotationRadians(Direction.EAST) + (float) (Math.PI / 2)) > eps
                    || Math.abs(WallSounderRenderer.rotationRadians(Direction.WEST) - (float) (Math.PI / 2)) > eps) {
                throw new AssertionError("Wall sounder emissive rotation does not match baked blockstate facing");
            }
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_WALL_SOUNDER_ROTATION_OK: east/west emissive glow matches baked model orientation");

            // The remote requester follows Create's original visual contract: redstone toggles the
            // POWERED blockstate and that state must bake to a genuinely different side texture.
            var requesterStates = ModBlocks.REMOTE_REDSTONE_REQUESTER.get().getStateDefinition().getPossibleStates();
            var unpoweredState = requesterStates.stream()
                    .filter(s -> s.getValue(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlock.AXIS)
                            == Direction.Axis.Z)
                    .filter(s -> !s.getValue(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlock.POWERED))
                    .findFirst().orElseThrow();
            var poweredState = requesterStates.stream()
                    .filter(s -> s.getValue(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlock.AXIS)
                            == Direction.Axis.Z)
                    .filter(s -> s.getValue(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlock.POWERED))
                    .findFirst().orElseThrow();
            var unpoweredModel = mc.getBlockRenderer().getBlockModel(unpoweredState);
            var poweredModel = mc.getBlockRenderer().getBlockModel(poweredState);
            verify(unpoweredModel, mc);
            verify(poweredModel, mc);
            var unpoweredSprites = spriteNames(unpoweredModel, unpoweredState);
            var poweredSprites = spriteNames(poweredModel, poweredState);
            var expectedOff = ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                    "block/remote_redstone_requester_unpowered");
            var expectedOn = ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                    "block/remote_redstone_requester_powered");
            if (!unpoweredSprites.contains(expectedOff) || !poweredSprites.contains(expectedOn)
                    || unpoweredSprites.equals(poweredSprites)) {
                throw new AssertionError("Remote requester powered/unpowered baked models are not visually distinct: off="
                        + unpoweredSprites + " on=" + poweredSprites);
            }
            if (!com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity.class
                    .isAssignableFrom(dev.distantstock.block.RemoteRedstoneRequesterBlockEntity.class)) {
                throw new AssertionError("Create requester effect packet cannot recognise the remote requester BE");
            }
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_REMOTE_REQUESTER_EFFECT_OK: powered model is distinct and Create effect packet accepts remote requester BE");

            if (net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
                // FluidLogistics' package renderer draws any fluid parcel registered in Create's
                // package partials itself: the shell in cutout, then the fluid. The shell this mod
                // used to draw from a mixin into that renderer came out solid and hid the fluid, so
                // that renderer has to stay free of ours.
                Class<?> fluidRenderer = Class.forName(
                        "com.yision.fluidlogistics.content.logistics.fluidPackage.client.FluidAwarePackageRenderer");
                if (Arrays.stream(fluidRenderer.getDeclaredMethods())
                        .anyMatch(m -> m.getName().contains("distantstock$renderRemoteFluidPackage"))) {
                    throw new AssertionError("A Distant Stock mixin draws the remote fluid parcel shell in FluidLogistics' renderer again, which hides the fluid");
                }
                var remoteFluidId = ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "remote_fluid_package");
                var remoteFluidModel = com.simibubi.create.AllPartialModels.PACKAGES.get(remoteFluidId);
                if (remoteFluidModel == null) {
                    throw new AssertionError("Remote fluid package has no Create package partial model");
                }
                verify(remoteFluidModel.get(), mc);
                LogUtils.getLogger().info(
                        "DISTANTSTOCK_REMOTE_FLUID_ENTITY_RENDERER_OK: blue 12x12 shell partial baked and registered where FluidLogistics' renderer looks for it");
            }
            assertCasingUsesConnectedTextures(mc);
            for (boolean powered : new boolean[]{false, true}) {
                var topPort = ModBlocks.TOWER_CASING.get().defaultBlockState()
                        .setValue(dev.distantstock.block.TowerCasingBlock.POWERED, powered)
                        .setValue(dev.distantstock.block.TowerCasingBlock.PORT,
                                dev.distantstock.block.TowerCasingBlock.Port.UP);
                try {
                    verify(mc.getBlockRenderer().getBlockModel(topPort), mc);
                } catch (AssertionError failure) {
                    throw new AssertionError("Tower casing UP fluid-port model is missing/broken: " + topPort,
                            failure);
                }
            }
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_TOWER_TOP_FLUID_PORT_OK: UP casing port baked for inactive/active states");
            var towerShaftField = dev.distantstock.client.TowerCoreRenderer.class.getDeclaredField("SHAFT");
            towerShaftField.setAccessible(true);
            verify(((PartialModel) towerShaftField.get(null)).get(), mc);
            LogUtils.getLogger().info(
                    "DISTANTSTOCK_TOWER_SHAFT_RENDERER_OK: dedicated kinetic tower shaft partial baked alongside ether level");
            int states = 0;
            for (var block : java.util.List.of(ModBlocks.CYAN_INDICATOR_LAMP.get(), ModBlocks.ORANGE_INDICATOR_LAMP.get(),
                    ModBlocks.RED_INDICATOR_LAMP.get(), ModBlocks.GREEN_INDICATOR_LAMP.get(),
                    ModBlocks.WHITE_INDICATOR_LAMP.get(), ModBlocks.BRASS_INDICATOR_LAMP.get())) {
                for (var state : block.getStateDefinition().getPossibleStates()) {
                    verify(mc.getBlockRenderer().getBlockModel(state), mc);
                    states++;
                }
            }
            for (var block : java.util.List.of(ModBlocks.STACK_LIGHT.get(), ModBlocks.CONDITION_LINKER.get())) {
                for (var state : block.getStateDefinition().getPossibleStates()) {
                    try {
                        verify(mc.getBlockRenderer().getBlockModel(state), mc);
                    } catch (AssertionError failure) {
                        throw new AssertionError("Condition model: " + state, failure);
                    }
                    states++;
                }
            }
            LogUtils.getLogger().info("DISTANTSTOCK_CONDITION_MODELS_OK: stack-light/linker states baked");

            var partials = dev.distantstock.block.SignalLampModels.all();
            for (var entry : partials.entrySet()) {
                try { verify(((PartialModel) entry.getValue()).get(), mc); }
                catch (AssertionError failure) { throw new AssertionError("Quarter model: " + entry.getKey(), failure); }
            }
            var gaugeField = dev.distantstock.block.RemoteGaugeModels.class.getDeclaredField("MODELS");
            gaugeField.setAccessible(true);
            var gaugePartials = (Map<?, ?>) gaugeField.get(null);
            for (var entry : gaugePartials.entrySet()) {
                try { verify(((PartialModel) entry.getValue()).get(), mc); }
                catch (AssertionError failure) { throw new AssertionError("Remote gauge model: " + entry.getKey(), failure); }
            }
            verify(com.simibubi.create.AllPartialModels.FACTORY_PANEL_WITH_BULB.get(), mc);
            // The resonator's arms and light column are partial models too, and a partial model is
            // only baked if something asked for it before the bake. The tower cap shipped with both
            // of them unbaked: what a player saw was the missing model, a purple-and-black cube
            // turning above the mast, while the inventory icon looked perfectly normal because it
            // comes from the block model. Nothing else in the game reports this.
            for (String part : new String[]{"ROTOR", "BEAM"}) {
                var resonatorField = ResonatorRenderer.class.getDeclaredField(part);
                resonatorField.setAccessible(true);
                try {
                    verify(((PartialModel) resonatorField.get(null)).get(), mc);
                } catch (AssertionError failure) {
                    throw new AssertionError("Resonator partial model: " + part, failure);
                }
            }
            // A sprite reaches the block atlas one of two ways: a baked model names it, or an atlas
            // definition lists it. The fluids ship as texture-only models and the dock's lift is
            // drawn straight from its renderer with no model at all, so both depend on
            // assets/minecraft/atlases/blocks.json. An unstitched sprite is not an error anywhere
            // else in the game; it simply draws as the purple-black checkerboard, which is why this
            // is the only place the mistake shows up as a failure instead of a screenshot.
            var atlas = mc.getModelManager().getAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
            var missing = atlas.getSprite(
                    net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()).contents().name();
            var expected = new java.util.ArrayList<ResourceLocation>();
            for (String fluid : new String[]{"ether", "molten_amethyst"}) {
                for (String kind : new String[]{"still", "flow"}) {
                    expected.add(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "fluid/" + fluid + "_" + kind));
                }
            }
            expected.add(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "block/dock_cap"));
            // The tower's models are generated from the art handoff, so a texture renamed or dropped
            // there reaches the game as a page of checkerboard with nothing upstream to catch it.
            for (String tower : new String[]{"andesite", "axis", "axis_top", "bearing", "bearing_top",
                    "brass", "cap", "casing", "casing_active", "casing_inactive", "core", "crystal",
                    "crystal_shell", "fluid_port_a", "ct_active", "ct_inactive",
                    "ct_active", "ct_inactive", "fluid", "fluid_port_a", "frame", "gearbox", "iron",
                    "polished", "shell"}) {
                expected.add(ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "block/tower/" + tower));
            }
            int sprites = 0;
            for (var name : expected) {
                if (atlas.getSprite(name).contents().name().equals(missing)) {
                    throw new AssertionError("Sprite was not stitched into the block atlas: " + name);
                }
                sprites++;
            }
            LogUtils.getLogger().info("DISTANTSTOCK_ATLAS_SPRITES_OK: {} sprites stitched", sprites);
            checkFluidTankArt(mc);
            checkLore();
            PonderSceneSmoke.check(mc);
            var dockGui = ResourceLocation.fromNamespaceAndPath(
                    DistantStock.MODID, "textures/gui/remote_dock.png");
            mc.getResourceManager().getResource(dockGui).orElseThrow(
                    () -> new AssertionError("Distant Dock GUI texture is missing: " + dockGui));
            LogUtils.getLogger().info("DISTANTSTOCK_DOCK_GUI_OK: remote dock panel texture is present");
            checkDockGroupPage(mc);
            checkDistantNetworkPage(mc);
            checkLoggerPage(mc);
            checkMonitorPages(mc);
            if (checkTerminalClick()) {
                LogUtils.getLogger().info("DISTANTSTOCK_TERMINAL_CLICK_OK: 点一下就有反应");
            }
            LogUtils.getLogger().info("DISTANTSTOCK_CLIENT_SMOKE_PASSED: {} block states, {} quarter-lamp models, {} remote gauge models, factory panel, client mixin",
                    states, partials.size(), gaugePartials.size());
            // Then do it all again, the way a player does. Everything above only proves the first
            // bake was right, and F3+T is the same bake a second time: a listener that cannot run
            // twice takes the casing's connected texture down with it and breaks nothing else
            // loudly enough to be noticed. KeyboardHandler calls exactly this method for F3+T.
            reload = mc.reloadResourcePacks();
        } catch (Throwable failure) {
            LogUtils.getLogger().error("DISTANTSTOCK_CLIENT_SMOKE_FAILED", failure);
            mc.stop();
        }
    }

    /**
     * The tanks: six sprites stitched, nine models baked, and a tint that lands on the fluid only.
     *
     * <p>Three things here fail silently in the game and nowhere else. A sprite that is not stitched
     * draws as the checkerboard. An {@code overrides} list that names the wrong models draws the same
     * icon at every fill level, which looks like a working tank. And a tint registered for the wrong
     * layer recolours the metal shell instead of the contents -- with the additional trap that
     * NeoForge gives vanilla water no client tint at all, so a provider that simply forwards
     * {@code getTintColor} paints a tank of water white. That last one is why the colour is compared
     * against "no colour" rather than merely against -1.
     */
    /**
     * The lore of everything that has one, which is Create's description shape: a summary line and
     * condition/behaviour pairs, keyed per item.
     *
     * <p>Three failures would show up only in front of a player, and one of them only in one
     * language: a modifier that was never registered, a language file that lost a line (which
     * renders as a raw translation id), and a line that {@code I18n.get} refuses to format -- that
     * one comes back as "Format error: ..." and is what an unescaped percent sign looks like.
     *
     * <p>Run in both smoke phases, because a description is built from the language manager and a
     * resource reload is exactly when that changes underneath it.
     */
    /** Verify separate body/shell passes as well as the armour mixin after resource reload. */
    private static void checkSuitRenderType() {
        if (Arrays.stream(net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer.class
                        .getDeclaredMethods())
                .noneMatch(m -> m.getName().contains("distantstock$translucentResonantQuartz"))) {
            throw new AssertionError("Armour render type mixin was not applied");
        }
        var suit = dev.distantstock.client.SuitRenderType.of(
                ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                        "textures/models/armor/ether_casing_layer_1.png"));
        // toString() prints the whole state, cull flag included, which is the property under test.
        if (!suit.toString().startsWith("RenderType[entity_translucent_cull")
                || !suit.toString().contains("cull[true]")) {
            throw new AssertionError("the suit is drawn with " + suit
                    + ", which draws the far side of every shell too");
        }
        var skinTexture = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
        var skin = dev.distantstock.client.SuitRenderType.skin(skinTexture);
        if (!skin.toString().contains("entity_cutout_no_cull")
                || !skin.toString().contains("no_transparency")) {
            throw new AssertionError("Visible suit wearer must establish opaque skin before glass: " + skin);
        }
        if (Arrays.stream(net.minecraft.client.renderer.entity.LivingEntityRenderer.class.getDeclaredMethods())
                .noneMatch(m -> m.getName().contains("distantstock$phaseBodyOut"))) {
            throw new AssertionError("Suit wearer skin/cloak mixin was not applied");
        }
        var other = dev.distantstock.client.SuitRenderType.of(ResourceLocation.withDefaultNamespace(
                "textures/models/armor/iron_layer_1.png"));
        if (!other.toString().contains("armor_cutout_no_cull")
                || !other.toString().contains("cull[false]")) {
            throw new AssertionError("armour that is not ours was switched to " + other);
        }
        LogUtils.getLogger().info(
                "DISTANTSTOCK_SUIT_RENDER_TYPE_OK: 皮肤使用 cutout、护甲保留混合+剔除，其他护甲不受影响");
    }

    private static void checkLore() {
        for (var item : java.util.List.of(
                dev.distantstock.item.ModItems.ETHER_CASING_HELMET.get(),
                dev.distantstock.item.ModItems.ETHER_CASING_CHESTPLATE.get(),
                dev.distantstock.item.ModItems.ETHER_CASING_LEGGINGS.get(),
                dev.distantstock.item.ModItems.ETHER_CASING_BOOTS.get(),
                dev.distantstock.item.ModItems.COPPER_FLUID_TANK.get(),
                dev.distantstock.item.ModItems.STURDY_FLUID_TANK.get(),
                dev.distantstock.item.ModItems.RESONANT_CANISTER.get(),
                dev.distantstock.item.ModItems.NETWORK_BROADCASTER.get(),
                dev.distantstock.item.ModItems.NETWORK_SPEAKER.get(),
                dev.distantstock.item.ModItems.ANNOUNCER.get())) {
            var modifier = com.simibubi.create.foundation.item.TooltipModifier.REGISTRY.get(item);
            if (modifier == null
                    || modifier == com.simibubi.create.foundation.item.TooltipModifier.EMPTY) {
                throw new AssertionError("no tooltip description is registered for " + item);
            }
            // Building it here is the check: ItemDescription skips a line whose key does not exist,
            // so an empty list means the piece would hover as a bare name in this language.
            var description = com.simibubi.create.foundation.item.ItemDescription.create(item,
                    net.createmod.catnip.lang.FontHelper.Palette.STANDARD_CREATE);
            if (description.lines().isEmpty()) {
                throw new AssertionError(item + " has no summary line in this language");
            }
            if (description.linesOnShift().isEmpty()) {
                throw new AssertionError(item + " has no condition/behaviour lines in this language");
            }
            for (var line : com.google.common.collect.Iterables.concat(
                    description.lines(), description.linesOnShift())) {
                String text = line.getString();
                if (text.contains("Format error:") || text.contains("Invalid lang formatting!")) {
                    throw new AssertionError(item + " renders an unformatted line: " + text);
                }
            }
        }
        LogUtils.getLogger().info(
                "DISTANTSTOCK_LORE_OK: 十件装备/设备的 Create 式描述都已注册，语言文件里的每一行都能正常渲染");
    }

    /**
     * The tanks' icons, which are drawn rather than baked and therefore cannot be checked by looking
     * at a model.
     *
     * <p>Four things have to hold. The three shells have to be in the atlas. Each tank's model has to
     * be a custom-rendered one, because that is the only thing that routes it to
     * {@code FluidTankItemRenderer} -- a tank whose model lost its {@code builtin/entity} parent
     * still bakes, still renders, and silently loses the fluid. Every fluid's still sprite has to be
     * in the atlas too, since the renderer samples it by name. And the tints have to be the ones the
     * table promises: water must not come out white (the whole reason the fallback exists) and a
     * fluid that declares its own texture must not be repainted with it.
     */
    private static void checkFluidTankArt(Minecraft mc) {
        var atlas = mc.getModelManager().getAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        var missing = atlas.getSprite(
                net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()).contents().name();

        var water = new net.neoforged.neoforge.fluids.FluidStack(
                net.minecraft.world.level.material.Fluids.WATER, 1000);
        var tea = new net.neoforged.neoforge.fluids.FluidStack(
                net.minecraft.core.registries.BuiltInRegistries.FLUID.get(
                        ResourceLocation.fromNamespaceAndPath("create", "tea")), 1000);

        for (var holder : ModItems.FLUID_TANKS) {
            var tank = (dev.distantstock.item.PortableFluidTankItem) holder.get();
            var shell = dev.distantstock.client.FluidTankItemRenderer.shellTexture(tank);
            for (var name : new ResourceLocation[]{shell,
                    ResourceLocation.fromNamespaceAndPath("minecraft", "block/water_still"),
                    ResourceLocation.fromNamespaceAndPath("create", "fluid/tea_still")}) {
                if (atlas.getSprite(name).contents().name().equals(missing)) {
                    throw new AssertionError("罐子要画的贴图没有进方块图集: " + name);
                }
            }

            ItemStack full = new ItemStack(tank);
            var handler = filled(full);
            if (handler == null) throw new AssertionError(tank + " has no fluid capability");
            BakedModel model = mc.getItemRenderer().getModel(full, null, null, 0);
            if (model == null || model == mc.getModelManager().getMissingModel()) {
                throw new AssertionError("罐子的模型缺了: " + tank);
            }
            // No quads on purpose: a custom-rendered model is a marker, and everything drawn comes
            // from FluidTankItemRenderer. Checking it for quads would be checking the wrong object.
            if (!model.isCustomRenderer()) {
                throw new AssertionError(tank + " 的模型不是自定义渲染的，图标会退回成一块空壳");
            }
            if (model.getTransforms().firstPersonRightHand
                    .equals(net.minecraft.client.renderer.block.model.ItemTransform.NO_TRANSFORM)) {
                throw new AssertionError(tank + " 丢了 item/generated 的手持姿态，拿在手上会是歪的");
            }

            // The window the renderer paints into has to be the one the artist left transparent.
            // Reading the shipped PNG is the only way to catch the two drifting apart: the light
            // metal is drawn at alpha 200 and the dark at 95, so anything else there means the
            // rectangle moved and the fluid is now being poured over the wrong pixels.
            var image = readImage(mc, ResourceLocation.fromNamespaceAndPath(DistantStock.MODID,
                    "textures/" + shell.getPath() + ".png"));
            for (int y = dev.distantstock.client.FluidTankItemRenderer.WINDOW_TOP;
                 y < dev.distantstock.client.FluidTankItemRenderer.WINDOW_BOTTOM; y++) {
                for (int x = dev.distantstock.client.FluidTankItemRenderer.WINDOW_X0;
                     x < dev.distantstock.client.FluidTankItemRenderer.WINDOW_X1; x++) {
                    int alpha = image.getPixelRGBA(x, y) >>> 24;
                    if (alpha == 0 || alpha == 255) {
                        throw new AssertionError(tank + " 的窗口 (" + x + "," + y + ") alpha=" + alpha
                                + "：观察窗要么全透要么不透，流体看不见");
                    }
                }
            }
            image.close();

            if (dev.distantstock.item.TankFluidColors.of(water) == 0xFFFFFFFF) {
                throw new AssertionError(tank + " 装水时是白的：兜底色表没接上");
            }
            // Create's tea registers a renderer and no tint. Falling through to the table would paint
            // the steel grey kept for unknown fluids over a perfectly good picture of tea.
            if (dev.distantstock.item.TankFluidColors.textureTint(tea) == 0xFF9FB6C4) {
                throw new AssertionError(tank + " 把有自己贴图的流体染成了未知流体的灰");
            }
        }
        LogUtils.getLogger().info(
                "DISTANTSTOCK_FLUID_TANK_ART_OK: 三档罐子都走自定义渲染，观察窗与外壳贴图对得上，"
                        + "水和茶各自的染色正确");
    }

    private static com.mojang.blaze3d.platform.NativeImage readImage(
            Minecraft mc, ResourceLocation texture) {
        var resource = mc.getResourceManager().getResource(texture).orElseThrow(
                () -> new AssertionError("贴图不在资源包里: " + texture));
        try (var stream = resource.open()) {
            return com.mojang.blaze3d.platform.NativeImage.read(stream);
        } catch (java.io.IOException e) {
            throw new AssertionError("读不了贴图 " + texture, e);
        }
    }

    private static net.neoforged.neoforge.fluids.capability.IFluidHandlerItem filled(ItemStack stack) {
        var handler = stack.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.ITEM);
        if (handler == null) return null;
        handler.fill(new net.neoforged.neoforge.fluids.FluidStack(
                        net.minecraft.world.level.material.Fluids.WATER, 1000),
                net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
        return handler;
    }

    /**
     * The casing's connected texture attaches by swapping its baked model, and a swap that silently
     * did not happen leaves a perfectly ordinary-looking block with no connection logic at all --
     * a wall of individual framed panels instead of one metal surface. Nothing else in the game
     * reports that, so it is asserted here, on the first bake and again after a reload.
     */
    private static void assertCasingUsesConnectedTextures(Minecraft mc) {
        for (var state : ModBlocks.TOWER_CASING.get().getStateDefinition().getPossibleStates()) {
            if (!(mc.getBlockRenderer().getBlockModel(state)
                    instanceof com.simibubi.create.foundation.block.connected.CTModel)) {
                throw new AssertionError("Distant casing is not using a connected-texture model: " + state);
            }
        }
    }

    private static java.util.Set<ResourceLocation> spriteNames(BakedModel model,
                                                                net.minecraft.world.level.block.state.BlockState state) {
        java.util.Set<ResourceLocation> out = new java.util.LinkedHashSet<>();
        RandomSource random = RandomSource.create(0xD157A17L);
        for (Direction side : Direction.values()) {
            for (var quad : model.getQuads(state, side, random)) out.add(quad.getSprite().contents().name());
        }
        for (var quad : model.getQuads(state, null, random)) out.add(quad.getSprite().contents().name());
        return out;
    }

    /**
     * 港组那一页能不能开出来、画不画得出来。
     *
     * <p>它是从一个手绘的按钮打开的（终端列表行上的「网络…」），而"点了没反应"这类问题读代码
     * 是看不出来的：命中区、屏幕的构造、init 里的布局，任何一环出错都只是"什么都没发生"。
     * 这里在真实客户端里把它开出来、跑一遍 init 和绘制 —— 抛异常就是失败，不会再悄悄过去。
     *
     * <p>它不绑菜单，所以标题界面上就能跑，不像下面那条要玩家。两版都画：自己建的（有输入框、
     * 有按钮）和别人的（只有只读的一行）。
     */
    private static void checkDockGroupPage(Minecraft mc) {
        var graphics = new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource());
        var mine = new dev.distantstock.net.DockGroupsS2C.Entry(java.util.UUID.randomUUID(),
                "测试地址", true, true, 2, "某人", java.util.List.of("甲", "乙"), true, false);
        var page = new dev.distantstock.client.DockGroupScreen(null, mine);
        page.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        page.render(graphics, 0, 0, 0f);

        var theirs = new dev.distantstock.net.DockGroupsS2C.Entry(java.util.UUID.randomUUID(),
                "别人的网络", true, false, 1, "某人", java.util.List.of(), false);
        var stranger = new dev.distantstock.client.DockGroupScreen(null, theirs);
        stranger.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        stranger.render(graphics, 0, 0, 0f);
        LogUtils.getLogger().info("DISTANTSTOCK_GROUP_PAGE_OK: 港组页面开得出、画得出来");
    }

    /** New Distant Stock network page: unjoined, joined member and authoritative owner all render. */
    private static void checkDistantNetworkPage(Minecraft mc) {
        var graphics = new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource());
        var page = new dev.distantstock.client.DistantNetworkScreen(null, false);
        page.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());

        page.apply(new dev.distantstock.net.DistantNetworkStateS2C(
                true, null, "", false, "", "", false));
        page.render(graphics, 0, 0, 0f);

        var networkId = java.util.UUID.randomUUID();
        page.apply(new dev.distantstock.net.DistantNetworkStateS2C(
                true, networkId, "Nexus", false, "", "未命名仓库", true));
        page.render(graphics, 0, 0, 0f);

        page.apply(new dev.distantstock.net.DistantNetworkStateS2C(
                true, networkId, "Nexus", true, "1F2A-5B7G", "中控仓", true));
        page.render(graphics, 0, 0, 0f);
        LogUtils.getLogger().info(
                "DISTANTSTOCK_DISTANT_NETWORK_PAGE_OK: 未加入、成员、创建者三种状态均可绘制");
    }

    /** Logger screen renders active, acknowledged and cleared rows without a world/menu. */
    private static void checkLoggerPage(Minecraft mc) {
        var graphics = new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource());
        var source = new net.minecraft.core.BlockPos(4, 70, 9);
        long now = System.currentTimeMillis();
        var rows = java.util.List.of(
                new dev.distantstock.net.OpenLoggerS2C.Row(java.util.UUID.randomUUID(), now - 5000, now,
                        dev.distantstock.event.EventRegistry.Severity.ERROR, "PARCEL_QUARANTINED",
                        "parcel", "deadbeef", "ownership conflict", true, false, false, 2),
                new dev.distantstock.net.OpenLoggerS2C.Row(java.util.UUID.randomUUID(), now - 9000, now - 3000,
                        dev.distantstock.event.EventRegistry.Severity.WARN, "DOCK_NO_ADDRESS",
                        "dock", "minecraft:overworld@1,2,3", "no receiving address", true, true, false, 1),
                new dev.distantstock.net.OpenLoggerS2C.Row(java.util.UUID.randomUUID(), now - 12000, now - 6000,
                        dev.distantstock.event.EventRegistry.Severity.INFO, "TEST_CLEARED",
                        "test", "smoke", "cleared event", false, false, false, 1));
        var snapshot = new dev.distantstock.net.OpenLoggerS2C(source,
                dev.distantstock.event.EventRegistry.Severity.INFO,
                dev.distantstock.block.LoggerBlockEntity.AlarmSoundMode.DING_DONG,
                java.util.UUID.randomUUID(), 16, rows);
        var page = new dev.distantstock.client.LoggerScreen(snapshot);
        page.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        page.render(graphics, 0, 0, 0f);
        page.update(new dev.distantstock.net.OpenLoggerS2C(source,
                dev.distantstock.event.EventRegistry.Severity.WARN,
                dev.distantstock.block.LoggerBlockEntity.AlarmSoundMode.BUZZER,
                null, 0, rows));
        page.render(graphics, 0, 0, 0f);
        LogUtils.getLogger().info("DISTANTSTOCK_LOGGER_PAGE_OK: 活动、已确认、已恢复事件均可绘制");
    }

    /**
     * 监视器链路 / 塔 / 诊断三页都画得出来，而且切页不能破坏布局。
     *
     * <p>塔页比链路页更高，背景由 Create 原生的 stock-keeper GUI 分片重复拼接：切页时
     * 屏幕顶点的位置得跟着变，否则高的那一页会顶到屏幕外面 —— 玩家截的图里"底部那行区块选区被切掉"
     * 就是这么来的。这里画一遍链路页、点一下页签、再画一遍塔页；两张底图少一张、或者切页后没重算
     * 位置，这里都会抛出来。
     */
    private static void checkMonitorPages(Minecraft mc) {
        var graphics = new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource());
        long base = net.minecraft.core.BlockPos.asLong(12, 104, 31);
        var tower = new dev.distantstock.routing.TowerReadout(true, base, "minecraft:overworld",
                6, 16, 512, 120, 5, 3,
                java.util.List.of(new dev.distantstock.routing.TowerReadout.Member(base, "II",
                        40, 16, true, 120, 4000, 512, false, 1, true, true, 3, 5)));
        var view = new dev.distantstock.link.LinkSnapshot.View("A", "B", 20, 5, 1, 2, 0,
                true, 19.5, 6, true, 12, 0, 1, 1,
                true, true, "node", "A服", "", 0, 0, 0, 0,
                12, 10, 1, 1, 0, 4, 1, 2, 1, 0, 0, tower);

        var monitor = new dev.distantstock.client.MonitorScreen(
                new net.minecraft.core.BlockPos(0, 0, 0), view);
        monitor.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        monitor.render(graphics, 0, 0, 0f);

        // 页签命中区直接跟 MonitorScreen 的 220x112 Bee Port 布局一致。
        int left = (mc.getWindow().getGuiScaledWidth() - 220) / 2;
        int top = (mc.getWindow().getGuiScaledHeight() - (112 + 24)) / 2 + 24;
        monitor.mouseClicked(left - 22 + 9, top + 8 + 9, 0);   // 塔
        monitor.render(graphics, 0, 0, 0f);
        monitor.mouseClicked(left - 22 + 9, top + 26 + 9, 0);  // 诊
        monitor.render(graphics, 0, 0, 0f);
        LogUtils.getLogger().info("DISTANTSTOCK_MONITOR_PAGES_OK: 监视器链路/塔/诊断三页均可绘制");
    }

    /**
     * 仓管界面「点一下有没有反应」。
     *
     * <p>玩家报的是"三个 UI 不跟手，港组那个点一下不弹窗，得先打一个字再退格"。这类毛病靠读代码
     * 判断不了 —— 焦点、命中区、绘制条件分散在三处，谁少一环都只是"没反应"。所以这里在真实客户端
     * 里把界面开起来，用程序点一下那个框，然后问它：你被聚焦了吗？退格能删掉字吗？
     *
     * <p>这是唯一能自动化的部分：弹窗画得对不对仍然要人看，但"点了没反应"这一条从此不会再回来。
     */
    private static boolean checkTerminalClick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) {
            // 冒烟跑在标题界面：没有世界就没有玩家，没有玩家就开不了仓管界面。跳过要说出来，
            // 不能让"没跑"看着像"跑过了"。
            LogUtils.getLogger().warn(
                    "DISTANTSTOCK_TERMINAL_CLICK_SKIPPED: 标题界面没有玩家，界面点击检查未运行");
            return false;
        }
        var menu = new dev.distantstock.menu.RequesterMenu(0, mc.player.getInventory(),
                net.minecraft.world.InteractionHand.MAIN_HAND);
        var screen = new dev.distantstock.client.RequesterScreen(menu, mc.player.getInventory(),
                net.minecraft.network.chat.Component.literal("smoke"));
        screen.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());

        // 找出「接收港组」那个框：EditBox 里提示文字是它自己的翻译键那一个。
        net.minecraft.client.gui.components.EditBox group = null;
        for (var child : screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.EditBox box
                    && box.getMessage().getString().equals(net.minecraft.network.chat.Component
                            .translatable("gui.distantstock.route.group").getString())) {
                group = box;
                break;
            }
        }
        if (group == null) {
            throw new AssertionError("界面里找不到接收港组那个输入框");
        }
        int cx = group.getX() + group.getWidth() / 2;
        int cy = group.getY() + group.getHeight() / 2;
        screen.mouseClicked(cx, cy, 0);
        if (screen.getFocused() != group) {
            throw new AssertionError("点了接收港组那个框，它没有被聚焦 —— 下拉列表的条件就不成立");
        }
        // 退格：上一个版本这里被 keyPressed 的"正在打字就吞掉"规则吃掉了。
        group.setValue("测试");
        screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0, 0);
        if (!group.getValue().equals("测")) {
            throw new AssertionError("退格没有删掉字：" + group.getValue());
        }
        return true;
    }

    private static void verify(BakedModel model, Minecraft mc) {
        if (model == null || model == mc.getModelManager().getMissingModel()) throw new AssertionError("Missing baked model");
        int quads = 0;
        for (int i = 0; i <= 6; i++) {
            for (var quad : model.getQuads(null, i == 6 ? null : Direction.values()[i], RandomSource.create(42))) {
                if (quad.getSprite().contents().name().getPath().contains("missingno")) throw new AssertionError("Missing texture");
                quads++;
            }
        }
        if (quads == 0) throw new AssertionError("Unexpected empty model");
    }
}
