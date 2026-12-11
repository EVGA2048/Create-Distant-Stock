package dev.distantstock.compat.fluidlogistics;

import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.PackagingRequest;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.yision.fluidlogistics.content.logistics.fluidPackage.FluidPackageItem;
import com.yision.fluidlogistics.content.logistics.fluidPackager.FluidPackagerBlockEntity;
import dev.distantstock.block.LoadedDevices;
import dev.distantstock.routing.TowerActivation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * The remote packager in fluid mode. {@link dev.distantstock.block.RemotePackagerBlock} builds it
 * for a machine whose state is in that mode, which placement decides from what the machine faces;
 * the mode does not change afterwards.
 *
 * <p>FluidLogistics gives a packager either items or fluids: once it is a {@code ResourcePackager},
 * its stock summary and its {@code attemptToSend} are the fluid ones. Both are inherited here as
 * they are. What this class adds is the tower gate, the Distant Stock parcel and the device
 * registry — the same three things {@link dev.distantstock.block.RemotePackagerBlockEntity} adds
 * to the item mode.
 */
public final class RemoteFluidPackagerBlockEntity extends FluidPackagerBlockEntity {
    public RemoteFluidPackagerBlockEntity(BlockPos pos, BlockState state) {
        this(FluidLogisticsCompat.REMOTE_FLUID_PACKAGER.get(), pos, state);
    }

    public RemoteFluidPackagerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /**
     * {@inheritDoc}
     *
     * <p>FluidLogistics takes over in {@code super}: the engine reads the first queued request,
     * drains the tank and puts the package in {@code heldBox} or the exit queue. Those packages are
     * the author's own item, so every one of them is changed into the Distant Stock parcel.
     */
    @Override
    public void attemptToSend(List<PackagingRequest> requests) {
        if (!TowerActivation.active(level, worldPosition)) {
            return;
        }
        super.attemptToSend(requests);
        boolean changed = false;
        if (!heldBox.isEmpty()) {
            ItemStack remote = asRemotePackage(heldBox);
            changed = remote != heldBox;
            heldBox = remote;
        }
        for (BigItemStack queued : queuedExitingPackages) {
            ItemStack remote = asRemotePackage(queued.stack);
            changed |= remote != queued.stack;
            queued.stack = remote;
        }
        if (changed) {
            notifyUpdate();
        }
    }

    @Override
    public boolean isTooBusyFor(LogisticallyLinkedBehaviour.RequestType type) {
        return !TowerActivation.active(level, worldPosition) || super.isTooBusyFor(type);
    }

    private static ItemStack asRemotePackage(ItemStack stack) {
        if (stack.isEmpty() || !PackageItem.isPackage(stack) || !FluidPackageItem.isFluidPackage(stack)
                || stack.getItem() == FluidLogisticsCompat.REMOTE_FLUID_PACKAGE.get()) {
            return stack;
        }
        // transmuteCopy keeps every component, the fluid contents among them. The parcel has to stay
        // a FluidPackageItem: the packing machine at the far end only unpacks its own.
        return stack.transmuteCopy(FluidLogisticsCompat.REMOTE_FLUID_PACKAGE.get());
    }

    @Override
    public void onLoad() {
        super.onLoad();
        LoadedDevices.add(this);
    }

    @Override
    public void onChunkUnloaded() {
        LoadedDevices.remove(this);
        super.onChunkUnloaded();
    }

    @Override
    public void destroy() {
        LoadedDevices.remove(this);
        super.destroy();
    }

    @Override
    public void remove() {
        LoadedDevices.remove(this);
        super.remove();
    }
}
