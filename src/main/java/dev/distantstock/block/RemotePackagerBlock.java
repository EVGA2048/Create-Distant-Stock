package dev.distantstock.block;

import com.simibubi.create.content.logistics.packager.PackagerBlock;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Create's packager casing with a remote-package block entity underneath. */
public final class RemotePackagerBlock extends PackagerBlock {
    /**
     * Whether the machine is in its fluid mode. The mode lives in the state because a client that
     * loads the chunk builds its block entities from the state alone; one kept only on the server's
     * block entity leaves every other player with a machine that shows nothing it does.
     */
    public static final BooleanProperty FLUID_MODE = BooleanProperty.create("fluid_mode");

    public RemotePackagerBlock(BlockBehaviour.Properties properties) {
        super(properties);
        // A boolean property comes out true in a default state. The default here is the item mode.
        registerDefaultState(defaultBlockState().setValue(FLUID_MODE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FLUID_MODE);
    }

    /**
     * Placed against a tank, the machine comes up in the fluid mode instead of the item mode. The
     * facing is what says which way it draws, so the mode is decided here, where Create picks the
     * facing. It is settled at placement: to change it, pick the machine up and place it again.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return withFluidMode(super.getStateForPlacement(context), context.getLevel(), context.getClickedPos());
    }

    /** {@code state} with the mode a remote packager takes at {@code pos}: the fluid mode when it faces a tank. */
    public BlockState withFluidMode(BlockState state, Level level, BlockPos pos) {
        if (state == null || !state.hasProperty(FLUID_MODE) || state.getValue(FLUID_MODE)
                || !net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
            return state;
        }
        return dev.distantstock.compat.fluidlogistics.FluidLogisticsCompat.hasFluidTarget(level, pos, state)
                ? state.setValue(FLUID_MODE, true)
                : state;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(FLUID_MODE) && net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")
                ? dev.distantstock.compat.fluidlogistics.FluidLogisticsCompat.fluidModeBlockEntity(pos, state)
                : super.newBlockEntity(pos, state);
    }

    @Override
    public BlockEntityType<? extends PackagerBlockEntity> getBlockEntityType() {
        return ModBlockEntities.REMOTE_PACKAGER.get();
    }
}
