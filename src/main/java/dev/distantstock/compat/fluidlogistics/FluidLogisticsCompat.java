package dev.distantstock.compat.fluidlogistics;

import com.simibubi.create.content.contraptions.actors.psi.PortableFluidInterfaceBlockEntity;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.foundation.blockEntity.IMultiBlockEntityContainer;
import com.yision.fluidlogistics.api.packager.PackageResourceDisplay;
import com.yision.fluidlogistics.api.packager.PackageResourceTypes;
import com.yision.fluidlogistics.api.packager.PackageResources;
import com.yision.fluidlogistics.content.logistics.fluidPackage.FluidPackageItem;
import dev.distantstock.DistantStock;
import dev.distantstock.block.ModBlockEntities;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.routing.OrderRouteDirectory;
import dev.distantstock.routing.RemoteOrderParcelStamp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/**
 * Optional bridge for Create: FluidLogistics.
 *
 * <p>This class is loaded only when FluidLogistics is present. Nothing outside this package names
 * its API types; callers use the registry id or static methods behind a ModList check, so Distant
 * Stock remains loadable without the addon.</p>
 */
public final class FluidLogisticsCompat {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, DistantStock.MODID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DistantStock.MODID);

    public static final DeferredHolder<Item, RemoteFluidPackageItem> REMOTE_FLUID_PACKAGE =
            ITEMS.register("remote_fluid_package",
                    () -> new RemoteFluidPackageItem(new Item.Properties()));

    /** The same block as the item mode's, with a second block entity type behind it. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RemoteFluidPackagerBlockEntity>>
            REMOTE_FLUID_PACKAGER = BLOCK_ENTITIES.register(ModBlockEntities.REMOTE_FLUID_PACKAGER_ID.getPath(),
            () -> BlockEntityType.Builder.of(RemoteFluidPackagerBlockEntity::new,
                    ModBlocks.REMOTE_PACKAGER.get()).build(null));

    private FluidLogisticsCompat() {
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(FluidLogisticsCompat::registerCapabilities);
    }

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, REMOTE_FLUID_PACKAGER.get(),
                (be, side) -> be.inventory);
    }

    public static Item remoteFluidPackage() {
        return REMOTE_FLUID_PACKAGE.get();
    }

    /**
     * Whether a remote packager placed at {@code pos} would face something its fluid mode could draw
     * from. Asks the same blocks, on the same side, that FluidLogistics' {@code TankManipulationBehaviour}
     * binds to once the fluid mode exists.
     */
    public static boolean hasFluidTarget(Level level, BlockPos pos, BlockState state) {
        Direction facing = state.getOptionalValue(BlockStateProperties.FACING).orElse(Direction.UP);
        BlockPos targetPos = pos.relative(facing.getOpposite());
        if (!level.isLoaded(targetPos)) {
            return false;
        }
        BlockEntity target = level.getBlockEntity(targetPos);
        if (target == null || target instanceof PortableFluidInterfaceBlockEntity) {
            return false;
        }
        // A tank that is part of a larger one holds its fluid at the controller.
        if (target instanceof IMultiBlockEntityContainer.Fluid multiblock) {
            BlockEntity controller = multiblock.getControllerBE();
            if (controller != null && level.getCapability(
                    Capabilities.FluidHandler.BLOCK, controller.getBlockPos(), null) != null) {
                return true;
            }
        }
        if (level.getCapability(Capabilities.FluidHandler.BLOCK, targetPos, facing) != null) {
            return true;
        }
        return level.getBlockState(targetPos).hasProperty(BlockStateProperties.LEVEL_HONEY);
    }

    /** The fluid mode's block entity, for a machine whose state says it is in that mode. */
    public static BlockEntity fluidModeBlockEntity(BlockPos pos, BlockState state) {
        return REMOTE_FLUID_PACKAGER.get().create(pos, state);
    }

    /**
     * FluidLogistics' form of a requested stack — the key a network summary counts by — or EMPTY
     * for an ordinary item. A compressed tank offered with any amount in it comes back as one key.
     */
    public static ItemStack requestKey(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !PackageResources.isBootstrapped()) {
            return ItemStack.EMPTY;
        }
        return PackageResources.normalizeKey(stack).orElse(ItemStack.EMPTY);
    }

    /** How much fluid one package holds, for a stack FluidLogistics stocks as a fluid; 0 for anything else. */
    public static int packageAmount(ItemStack stack) {
        return isResource(stack) ? PackageResourceTypes.getFluidPerPackage() : 0;
    }

    /**
     * What one click adds in the stock keeper's order list for this resource, with the shift and
     * control modifiers as that screen reads them. 0 for an ordinary item.
     */
    public static int requestStep(ItemStack stack, boolean shift, boolean control) {
        if (!isResource(stack)) {
            return 0;
        }
        return PackageResources.adjustAmount(stack, new PackageResourceDisplay.Adjustment(1, true,
                shift, control, 1, Integer.MAX_VALUE, 1,
                PackageResourceDisplay.Interaction.STOCK_KEEPER)).orElse(0);
    }

    /** The amount as FluidLogistics' own stock ticker writes it, or null for an ordinary item. */
    public static String amountLabel(ItemStack stack, int amount) {
        if (!isResource(stack)) {
            return null;
        }
        return PackageResources.formatAmount(stack, amount,
                PackageResourceDisplay.Format.COMPACT).orElse(null);
    }

    /** Name and amount for a stock row, the way FluidLogistics' own lists show it; null for an ordinary item. */
    public static List<Component> stockTooltip(ItemStack stack, int amount) {
        if (!isResource(stack)) {
            return null;
        }
        return PackageResources.tooltipOf(stack, amount, false).orElse(null);
    }

    /** Whether FluidLogistics stocks this as a resource rather than an item. Only fluids, so far. */
    private static boolean isResource(ItemStack stack) {
        return stack != null && !stack.isEmpty() && PackageResources.isBootstrapped()
                && PackageResources.findType(stack).isPresent();
    }

    /**
     * Upgrade one FluidLogistics parcel only when it belongs to an order remembered by Distant Stock.
     * Manual/redstone fluid parcels have no remembered remote order and stay exactly as the author
     * designed them.
     */
    public static ItemStack promoteIfRemoteOrder(ItemStack stack, MinecraftServer server) {
        if (stack == null || stack.isEmpty() || server == null || !PackageItem.isPackage(stack)
                || !PackageItem.hasOrderData(stack)) {
            return stack;
        }

        boolean fluidPackage = FluidPackageItem.isFluidPackage(stack);
        boolean alreadyRemote = stack.getItem() == REMOTE_FLUID_PACKAGE.get();
        if (!fluidPackage && !alreadyRemote) {
            return stack;
        }

        int orderId = PackageItem.getOrderId(stack);
        OrderRouteDirectory directory = OrderRouteDirectory.get(server);
        if (directory.find(orderId).isEmpty()) {
            return stack;
        }

        ItemStack remote = alreadyRemote ? stack : stack.transmuteCopy(REMOTE_FLUID_PACKAGE.get());
        RemoteOrderParcelStamp.stamp(remote, server);
        return remote;
    }
}
