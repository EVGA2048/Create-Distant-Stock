package dev.distantstock.block;

import dev.distantstock.DistantStock;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DistantStock.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DockBlockEntity>> DOCK =
            BES.register("dock", () -> BlockEntityType.Builder.of(ModBlockEntities::dockEntity,
                    ModBlocks.DOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DiagnosticFrogportBlockEntity>> DIAGNOSTIC_FROGPORT =
            BES.register("diagnostic_frogport", () -> BlockEntityType.Builder.of(
                    DiagnosticFrogportBlockEntity::new, ModBlocks.DIAGNOSTIC_FROGPORT.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CacheFrogportBlockEntity>> CACHE_FROGPORT =
            BES.register("cache_frogport", () -> BlockEntityType.Builder.of(
                    CacheFrogportBlockEntity::new, ModBlocks.CACHE_FROGPORT.get()).build(null));

    private static DockBlockEntity dockEntity(net.minecraft.core.BlockPos pos,
                                              net.minecraft.world.level.block.state.BlockState state) {
        return new DockBlockEntity(DOCK.get(), pos, state);
    }
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GaugeBlockEntity>> GAUGE =
            BES.register("gauge", () -> BlockEntityType.Builder.of(GaugeBlockEntity::new, ModBlocks.GAUGE.get()).build(null));
    /**
     * The remote gauge board is ours rather than Create's panel entity: each of its panels can be
     * bound to a warehouse on another server and will order from it, which needs state Create has no
     * place to keep.
     *
     * <p>The registry id is unchanged, so a board placed before this was a
     * {@code FactoryPanelBlockEntity} loads into this class and keeps every panel, filter and
     * setting it had: the id is what a saved block entity is looked up by, and the panels' data is
     * read by the superclass either way.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RemoteGaugeBlockEntity>> REMOTE_GAUGE =
            BES.register("remote_gauge", () -> BlockEntityType.Builder.of(RemoteGaugeBlockEntity::new,
                    ModBlocks.REMOTE_GAUGE.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MonitorBlockEntity>> MONITOR =
            BES.register("monitor", () -> BlockEntityType.Builder.of(MonitorBlockEntity::new, ModBlocks.MONITOR.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LoggerBlockEntity>> LOGGER =
            BES.register("logger", () -> BlockEntityType.Builder.of(LoggerBlockEntity::new,
                    ModBlocks.LOGGER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StackLightBlockEntity>> STACK_LIGHT =
            BES.register("stack_light", () -> BlockEntityType.Builder.of(StackLightBlockEntity::new,
                    ModBlocks.STACK_LIGHT.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WallSounderBlockEntity>> WALL_SOUNDER =
            BES.register("wall_sounder", () -> BlockEntityType.Builder.of(WallSounderBlockEntity::new,
                    ModBlocks.RED_WALL_SOUNDER.get(), ModBlocks.ORANGE_WALL_SOUNDER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ConditionLinkerBlockEntity>> CONDITION_LINKER =
            BES.register("condition_linker", () -> BlockEntityType.Builder.of(ConditionLinkerBlockEntity::new,
                    ModBlocks.CONDITION_LINKER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AnnouncerBlockEntity>> ANNOUNCER =
            BES.register("announcer", () -> BlockEntityType.Builder.of(AnnouncerBlockEntity::new,
                    ModBlocks.ANNOUNCER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NetworkBroadcasterBlockEntity>> NETWORK_BROADCASTER =
            BES.register("network_broadcaster", () -> BlockEntityType.Builder.of(NetworkBroadcasterBlockEntity::new,
                    ModBlocks.NETWORK_BROADCASTER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NetworkSpeakerBlockEntity>> NETWORK_SPEAKER =
            BES.register("network_speaker", () -> BlockEntityType.Builder.of(NetworkSpeakerBlockEntity::new,
                    ModBlocks.NETWORK_SPEAKER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NixieClockBlockEntity>> NIXIE_CLOCK =
            BES.register("nixie_clock", () -> BlockEntityType.Builder.of(NixieClockBlockEntity::new,
                    ModBlocks.NIXIE_CLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RemotePackagerBlockEntity>> REMOTE_PACKAGER =
            BES.register("remote_packager", () -> BlockEntityType.Builder.of(RemotePackagerBlockEntity::new,
                    ModBlocks.REMOTE_PACKAGER.get()).build(null));

    /**
     * The remote packager's fluid mode, behind the same block. The FluidLogistics bridge registers
     * it when that addon is present; the id lives here so the rest of the mod can recognise it
     * without naming any of the addon's classes.
     */
    public static final net.minecraft.resources.ResourceLocation REMOTE_FLUID_PACKAGER_ID =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(DistantStock.MODID, "remote_fluid_packager");
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SignalPanelBlockEntity>> SIGNAL_PANEL =
            BES.register("signal_panel", () -> BlockEntityType.Builder.of(SignalPanelBlockEntity::new,
                    ModBlocks.SIGNAL_PANEL.get()).build(null));

    /**
     * The casing's, which exists so pipes will look at it. See {@link TowerCasingBlockEntity}.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TowerCasingBlockEntity>> TOWER_CASING =
            BES.register("tower_casing", () -> BlockEntityType.Builder.of(TowerCasingBlockEntity::new,
                    ModBlocks.TOWER_CASING.get()).build(null));

    /** Same registry id as Create's would be, so nothing about the block is shared with it. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RemoteRedstoneRequesterBlockEntity>> REMOTE_REDSTONE_REQUESTER =
            BES.register("remote_redstone_requester", () -> BlockEntityType.Builder.of(
                    RemoteRedstoneRequesterBlockEntity::new, ModBlocks.REMOTE_REDSTONE_REQUESTER.get()).build(null));

    /**
     * The core is a kinetic block entity because it is the tower's only rotating part, and the tier
     * lives here too: the table a tower has reached follows from the mast above it, which this walks.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TowerCoreBlockEntity>> TOWER_CORE =
            BES.register("tower_core", () -> BlockEntityType.Builder.of(TowerCoreBlockEntity::new,
                    ModBlocks.TOWER_CORE.get()).build(null));

    /**
     * The resonator's arms turn about the block's centre and sweep past its sides, so they are drawn
     * by a renderer rather than baked into the model. Nothing else about the tower needs a block
     * entity yet — the casing, core and couplers are all stateless.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ResonatorBlockEntity>> ETHER_RESONATOR =
            BES.register("ether_resonator", () -> BlockEntityType.Builder.of(ResonatorBlockEntity::new,
                    ModBlocks.ETHER_RESONATOR.get()).build(null));

    private ModBlockEntities() {
    }
}
