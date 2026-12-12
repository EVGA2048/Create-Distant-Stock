package dev.distantstock;

import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.PackagerBlock;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagingRequest;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.LogisticsNetwork;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlock;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import dev.distantstock.block.ModBlockEntities;
import dev.distantstock.block.ModBlocks;
import dev.distantstock.block.RemotePackagerBlockEntity;
import dev.distantstock.link.PackageCodec;
import dev.distantstock.link.PayloadManifest;
import dev.distantstock.routing.OrderRouteDirectory;
import dev.distantstock.routing.RemoteRoute;
import dev.distantstock.routing.RemoteRouteData;
import dev.distantstock.stock.CreateStock;
import dev.distantstock.stock.StockCache;
import dev.distantstock.stock.StockKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.commons.lang3.mutable.MutableBoolean;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/** Optional-compat regression tests; when FluidLogistics is absent this class verifies nothing loads. */
@GameTestHolder("distantstock")
@PrefixGameTestTemplate(false)
public final class FluidLogisticsCompatGameTests {
    @GameTest(template = "empty")
    public static void remoteFluidPackageExistsOnlyWithAddonAndPreservesOriginalParcelData(GameTestHelper h)
            throws Exception {
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.assertTrue(!BuiltInRegistries.ITEM.containsKey(
                            ResourceLocation.fromNamespaceAndPath("distantstock", "remote_fluid_package")),
                    "remote fluid package registered even though FluidLogistics is absent");
            h.succeed();
            return;
        }

        var originalId = ResourceLocation.fromNamespaceAndPath("fluidlogistics", "fluid_package");
        var remoteId = ResourceLocation.fromNamespaceAndPath("distantstock", "remote_fluid_package");
        h.assertTrue(BuiltInRegistries.ITEM.containsKey(originalId),
                "FluidLogistics package is missing while addon reports loaded");
        h.assertTrue(BuiltInRegistries.ITEM.containsKey(remoteId),
                "Distant Stock did not conditionally register its FluidLogistics subclass");

        var originalItem = BuiltInRegistries.ITEM.get(originalId);
        var remoteItem = BuiltInRegistries.ITEM.get(remoteId);

        int order = 7401;
        ItemStack original = new ItemStack(originalItem);
        PackageItem.addAddress(original, "FLUID-REMOTE-TEST");
        PackageItem.setOrder(original, order, 0, true, 0, true,
                PackageOrderWithCrafts.simple(List.of()));

        RemoteRoute route = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        var directory = OrderRouteDirectory.get(h.getLevel().getServer());
        h.assertTrue(directory.remember(List.of(request(order)), route, "HOME-FLUID"),
                "could not remember route for fluid compat test");

        Class<?> compat = Class.forName("dev.distantstock.compat.fluidlogistics.FluidLogisticsCompat");
        Method promote = compat.getMethod("promoteIfRemoteOrder", ItemStack.class,
                net.minecraft.server.MinecraftServer.class);
        ItemStack remote = (ItemStack) promote.invoke(null, original, h.getLevel().getServer());

        h.assertTrue(remote.getItem() == remoteItem,
                "remote order stayed as the author's local fluid package");
        h.assertTrue("FLUID-REMOTE-TEST".equals(PackageItem.getAddress(remote)),
                "promotion lost the original package address/data components");
        h.assertTrue(PackageItem.getOrderId(remote) == order,
                "promotion lost Create order data");
        h.assertTrue(RemoteRouteData.read(remote).filter(route::equals).isPresent(),
                "promoted fluid package did not receive Distant Stock route metadata");

        ItemStack local = new ItemStack(originalItem);
        PackageItem.setOrder(local, 7402, 0, true, 0, true,
                PackageOrderWithCrafts.simple(List.of()));
        ItemStack untouched = (ItemStack) promote.invoke(null, local, h.getLevel().getServer());
        h.assertTrue(untouched.getItem() == originalItem,
                "ordinary FluidLogistics package was recoloured without a remembered remote order");

        directory.consume(order);
        h.succeed();
    }


    @GameTest(template = "empty")
    public static void latestResourcePackagerOutputPromotesRemoteFluidOrder(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.succeed();
            return;
        }

        var fluidPackagerId = ResourceLocation.fromNamespaceAndPath("fluidlogistics", "fluid_packager");
        var fluidPackageId = ResourceLocation.fromNamespaceAndPath("fluidlogistics", "fluid_package");
        h.assertTrue(BuiltInRegistries.BLOCK.containsKey(fluidPackagerId),
                "FluidLogistics 1.3.x fluid packager block is missing");
        h.assertTrue(BuiltInRegistries.ITEM.containsKey(fluidPackageId),
                "FluidLogistics 1.3.x fluid package item is missing");

        var pos = h.absolutePos(new net.minecraft.core.BlockPos(2, 2, 2));
        h.getLevel().setBlock(pos, BuiltInRegistries.BLOCK.get(fluidPackagerId).defaultBlockState(), 3);
        h.assertTrue(h.getLevel().getBlockEntity(pos)
                        instanceof com.simibubi.create.content.logistics.packager.PackagerBlockEntity,
                "FluidLogistics 1.3.x fluid packager no longer derives from Create PackagerBlockEntity");
        var owner = (com.simibubi.create.content.logistics.packager.PackagerBlockEntity)
                h.getLevel().getBlockEntity(pos);

        int order = 7410;
        ItemStack produced = new ItemStack(BuiltInRegistries.ITEM.get(fluidPackageId));
        PackageItem.addAddress(produced, "FLUID-ENGINE-REMOTE");
        PackageItem.setOrder(produced, order, 0, true, 0, true,
                PackageOrderWithCrafts.simple(List.of()));

        RemoteRoute route = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        var directory = OrderRouteDirectory.get(h.getLevel().getServer());
        h.assertTrue(directory.remember(List.of(request(order)), route, "HOME-FLUID-ENGINE"),
                "could not remember route for latest FluidLogistics engine test");

        Class<?> resourcePackagers = Class.forName("com.yision.fluidlogistics.api.packager.ResourcePackagers");
        Object optional = resourcePackagers
                .getMethod("ownerOf", com.simibubi.create.content.logistics.packager.PackagerBlockEntity.class)
                .invoke(null, owner);
        Object resourcePackager = ((java.util.Optional<?>) optional).orElseThrow();

        Class<?> engine = Class.forName(
                "com.yision.fluidlogistics.content.logistics.packageResource.ResourcePackagerEngine");
        Method output = java.util.Arrays.stream(engine.getDeclaredMethods())
                .filter(method -> method.getName().equals("output") && method.getParameterCount() == 3)
                .findFirst().orElseThrow();
        output.setAccessible(true);
        output.invoke(null, owner, resourcePackager, produced);

        var remoteId = ResourceLocation.fromNamespaceAndPath("distantstock", "remote_fluid_package");
        h.assertTrue(BuiltInRegistries.ITEM.getKey(owner.heldBox.getItem()).equals(remoteId),
                "FluidLogistics 1.3.x ResourcePackagerEngine output bypassed Distant Stock promotion");
        h.assertTrue(PackageItem.getOrderId(owner.heldBox) == order,
                "latest FluidLogistics promotion lost Create order data");
        h.assertTrue(RemoteRouteData.read(owner.heldBox).filter(route::equals).isPresent(),
                "latest FluidLogistics output did not receive Distant Stock route metadata");

        directory.consume(order);
        h.succeed();
    }


    @GameTest(template = "empty")
    public static void latestFluidContentsSurvivePromotionAndWireCodec(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.succeed();
            return;
        }

        var fluidPackageId = ResourceLocation.fromNamespaceAndPath("fluidlogistics", "fluid_package");
        ItemStack original = new ItemStack(BuiltInRegistries.ITEM.get(fluidPackageId));
        FluidStack water = new FluidStack(Fluids.WATER, 1000);

        Class<?> contentHelper = Class.forName(
                "com.yision.fluidlogistics.content.logistics.fluidPackage.FluidPackageContentHelper");
        contentHelper.getMethod("setCanonicalContents", ItemStack.class, FluidStack.class)
                .invoke(null, original, water);

        int order = 7420;
        PackageItem.addAddress(original, "FLUID-WIRE-REMOTE");
        PackageItem.setOrder(original, order, 0, true, 0, true,
                PackageOrderWithCrafts.simple(List.of()));
        RemoteRoute route = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        var directory = OrderRouteDirectory.get(h.getLevel().getServer());
        h.assertTrue(directory.remember(List.of(request(order)), route, "HOME-FLUID-WIRE"),
                "could not remember route for fluid wire-format test");

        Class<?> compat = Class.forName("dev.distantstock.compat.fluidlogistics.FluidLogisticsCompat");
        ItemStack remote = (ItemStack) compat
                .getMethod("promoteIfRemoteOrder", ItemStack.class, net.minecraft.server.MinecraftServer.class)
                .invoke(null, original, h.getLevel().getServer());

        PayloadManifest manifest = PayloadManifest.fromPackage(remote);
        h.assertTrue(manifest.itemIds().contains("fluidlogistics:compressed_storage_tank"),
                "remote fluid package manifest missed FluidLogistics compressed tank payload");
        h.assertTrue(manifest.componentIds().contains("fluidlogistics:fluid_tank_content"),
                "remote fluid package manifest missed FluidLogistics 1.3.x fluid DataComponent");

        String encoded = PackageCodec.encode(remote, h.getLevel().registryAccess());
        h.assertTrue(!encoded.isBlank(), "remote fluid package failed Distant Stock wire encoding");
        ItemStack decoded = PackageCodec.decode(encoded, h.getLevel().registryAccess());
        h.assertTrue(!decoded.isEmpty(), "remote fluid package failed Distant Stock wire decoding");

        FluidStack decodedFluid = (FluidStack) contentHelper
                .getMethod("getSingleContainedFluid", ItemStack.class)
                .invoke(null, decoded);
        h.assertTrue(!decodedFluid.isEmpty()
                        && FluidStack.isSameFluidSameComponents(water, decodedFluid)
                        && decodedFluid.getAmount() == water.getAmount(),
                "FluidLogistics 1.3.x fluid contents changed across remote promotion/wire codec: "
                        + decodedFluid);
        h.assertTrue(RemoteRouteData.read(decoded).filter(route::equals).isPresent(),
                "Distant Stock route metadata was lost during fluid package wire round-trip");

        directory.consume(order);
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void remotePackagerOnATankTakesTheFluidModeAndOnAChestDoesNot(GameTestHelper h)
            throws Exception {
        var level = h.getLevel();
        BlockPos fluidPos = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos itemPos = h.absolutePos(new BlockPos(6, 2, 6));
        h.assertTrue(!ModBlocks.REMOTE_PACKAGER.get().defaultBlockState()
                        .getValue(dev.distantstock.block.RemotePackagerBlock.FLUID_MODE),
                "the default state of a remote packager is the fluid mode");
        level.setBlock(fluidPos.below(), BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("create:fluid_tank")).defaultBlockState(), 3);
        level.setBlock(itemPos.below(), net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        placeRemotePackager(h, fluidPos);
        placeRemotePackager(h, itemPos);

        BlockEntity fluidMode = level.getBlockEntity(fluidPos);
        BlockEntity itemMode = level.getBlockEntity(itemPos);
        h.assertTrue(fluidMode instanceof PackagerBlockEntity && itemMode instanceof PackagerBlockEntity
                        && RemotePackagerBlockEntity.isRemote((PackagerBlockEntity) fluidMode)
                        && RemotePackagerBlockEntity.isRemote((PackagerBlockEntity) itemMode),
                "a remote packager stopped counting as one once placement chose its mode");
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.assertTrue(!BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(ModBlockEntities.REMOTE_FLUID_PACKAGER_ID),
                    "remote fluid packager was registered even though FluidLogistics is absent");
            h.assertTrue(fluidMode instanceof RemotePackagerBlockEntity,
                    "remote packager took a fluid mode without FluidLogistics");
            h.succeed();
            return;
        }
        Class<?> fluidPackager = Class.forName(
                "com.yision.fluidlogistics.content.logistics.fluidPackager.FluidPackagerBlockEntity");
        h.assertTrue(fluidPackager.isInstance(fluidMode),
                "remote packager placed on a tank stayed in item mode");
        h.assertTrue(itemMode instanceof RemotePackagerBlockEntity
                        && itemMode.getType() == ModBlockEntities.REMOTE_PACKAGER.get(),
                "remote packager placed on a chest took the fluid mode");
        h.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, fluidPos, Direction.UP) != null,
                "fluid-mode remote packager exposes no item capability");
        // A client that loads the chunk has nothing but the state to build its block entities from.
        BlockEntity rebuilt = ModBlocks.REMOTE_PACKAGER.get()
                .newBlockEntity(fluidPos, level.getBlockState(fluidPos));
        h.assertTrue(fluidPackager.isInstance(rebuilt),
                "a chunk rebuilt from its states did not rebuild the fluid-mode packager");
        // onLoad is a tick late.
        h.runAfterDelay(3, () -> {
            var devices = dev.distantstock.block.LoadedDevices.packagers();
            h.assertTrue(devices.contains(fluidMode),
                    "fluid-mode remote packager did not register as a device a tower can carry");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void fluidStockIsCountedByItsKeyAndNotByItsItem(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.succeed();
            return;
        }
        Method createFluidKey = Class.forName("com.yision.fluidlogistics.api.packager.PackageResourceTypes")
                .getMethod("createFluidKey", FluidStack.class);
        ItemStack water = (ItemStack) createFluidKey.invoke(null, new FluidStack(Fluids.WATER, 1000));
        ItemStack lava = (ItemStack) createFluidKey.invoke(null, new FluidStack(Fluids.LAVA, 1000));
        String tankItem = BuiltInRegistries.ITEM.getKey(water.getItem()).toString();
        var registries = h.getLevel().registryAccess();

        var summary = new com.simibubi.create.content.logistics.packager.InventorySummary();
        summary.add(water, 64000);
        h.assertTrue(CreateStock.canFulfillExact(summary, List.of(new StockCache.Entry(tankItem, 64000, water))),
                "a terminal line carrying the fluid's own key was refused");
        h.assertTrue(!CreateStock.canFulfillExact(summary, List.of(new StockCache.Entry(tankItem, 1))),
                "a bare tank item was counted as a fluid");
        h.assertTrue(!CreateStock.canFulfillExact(summary, List.of(new StockCache.Entry(tankItem, 1, lava))),
                "an order for lava was matched against water");

        // The tank item a player puts in a requester holds however much it was filled with.
        ItemStack offered = water.copy();
        Class.forName("com.yision.fluidlogistics.content.logistics.fluidPackage.CompressedTankItem")
                .getMethod("setFluid", ItemStack.class, FluidStack.class)
                .invoke(null, offered, new FluidStack(Fluids.WATER, 2));
        h.assertTrue(!ItemStack.isSameItemSameComponents(offered, water),
                "test setup: the offered tank is already in the form the summary keeps");
        var line = StockKeys.line(offered, 1000, registries);
        h.assertTrue(tankItem.equals(line.itemId()) && !line.keyNbt().isEmpty(),
                "an order line for a fluid carried no key");
        h.assertTrue(line.keyNbt().length() <= StockKeys.MAX_CHARS,
                "a fluid key does not fit the wire bound: " + line.keyNbt().length());
        h.assertTrue(CreateStock.canFulfillExact(summary, List.of(StockKeys.entry(line, registries))),
                "a fluid's order line did not survive its wire form");
        h.assertTrue(StockKeys.decode(line.keyNbt(), "minecraft:stone", registries).isEmpty(),
                "a key naming another item than its line was accepted");
        h.assertTrue(StockKeys.encode(new ItemStack(Items.STONE), registries).isEmpty(),
                "a plain item was given a key");

        // A key that cannot be read does not turn its line into the plain tank item.
        h.assertTrue(StockKeys.entry(new dev.distantstock.link.LinkQueues.Line(
                tankItem, 1000, "bm90IGEga2V5"), registries) == null,
                "a line whose key cannot be read came back as the plain tank item");

        // A key is written as one item, however many the stack it was taken from holds.
        ItemStack named = new ItemStack(Items.NAME_TAG, 200);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("a pile of tags"));
        String pile = StockKeys.encode(named, registries);
        h.assertTrue(!pile.isEmpty() && ItemStack.isSameItemSameComponents(named,
                        StockKeys.decode(pile, "minecraft:name_tag", registries)),
                "a key taken from a stack of 200 was not written as one item");
        h.assertTrue(StockKeys.rowKey(named, registries).getCount() == 1,
                "a stock row kept a key that is more than one item");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void terminalOrderForAFluidIsPackedAsARemoteFluidPackage(GameTestHelper h) {
        if (!ModList.get().isLoaded("fluidlogistics")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        UUID freq = UUID.randomUUID();
        var linkState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:stock_link")).defaultBlockState()
                .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
        Direction targetSide = PackagerLinkBlock.getConnectedDirection(linkState).getOpposite();
        BlockPos linkPos = h.absolutePos(new BlockPos(3, 4, 3));
        var link = stockLink(h, linkState, linkPos);
        BlockPos packagerPos = linkPos.relative(targetSide);
        BlockPos tankPos = packagerPos.below();
        level.setBlock(tankPos, BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("create:fluid_tank")).defaultBlockState(), 3);
        var tank = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, null);
        h.assertTrue(tank != null, "test tank did not create");
        int filled = tank.fill(new FluidStack(Fluids.WATER, 4000), IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(filled == 4000, "test tank took " + filled + " mB of 4000");

        placeRemotePackager(h, packagerPos);
        BlockEntity packager = level.getBlockEntity(packagerPos);
        h.assertTrue(packager instanceof PackagerBlockEntity && !(packager instanceof RemotePackagerBlockEntity)
                        && RemotePackagerBlockEntity.isRemote((PackagerBlockEntity) packager),
                "remote packager on a tank under a stock link is not in fluid mode");
        TestTowers.carried(h, packagerPos);

        // A plain item shares the network, on a packager of Create's own. Its row has to stay an id
        // and a count, which is all a peer on any build has ever needed to read one. A packager
        // finds the container under it one tick after it is placed, so the rest waits two.
        BlockPos itemLinkPos = h.absolutePos(new BlockPos(8, 4, 3));
        var itemLink = stockLink(h, linkState, itemLinkPos);
        BlockPos itemPackagerPos = itemLinkPos.relative(targetSide);
        level.setBlock(itemPackagerPos.below(), Blocks.BARREL.defaultBlockState(), 3);
        ((RandomizableContainerBlockEntity) level.getBlockEntity(itemPackagerPos.below()))
                .setItem(0, new ItemStack(Items.IRON_INGOT, 16));
        level.setBlock(itemPackagerPos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:packager"))
                .defaultBlockState().setValue(PackagerBlock.FACING, Direction.UP), 3);

        var logistics = new LogisticsNetwork(freq);
        var orderDirectory = OrderRouteDirectory.get(level.getServer());
        ItemStack[] parcel = {ItemStack.EMPTY};
        h.runAfterDelay(2, () -> {
            try {
                com.simibubi.create.Create.LOGISTICS.logisticsNetworks.put(freq, logistics);
                joinNetwork(logistics, link, freq, level, linkPos);
                h.assertTrue(link.getPackager() == packager,
                        "the stock link does not lead to the fluid-mode packager");
                h.assertTrue(RemotePackagerBlockEntity.canPack(freq),
                        "a network holding only a fluid-mode remote packager was said to have no packager");
                joinNetwork(logistics, itemLink, freq, level, itemLinkPos);

                List<StockCache.Entry> rows = CreateStock.summary(freq);
                StockCache.Entry fluidRow = rows.stream().filter(row -> !row.key.isEmpty()).findFirst().orElse(null);
                h.assertTrue(fluidRow != null && fluidRow.count == filled
                                && "fluidlogistics:compressed_storage_tank".equals(fluidRow.itemId),
                        "the tank's contents did not reach the terminal stock as one keyed row");
                StockCache.Entry ironRow = rows.stream()
                        .filter(row -> "minecraft:iron_ingot".equals(row.itemId)).findFirst().orElse(null);
                h.assertTrue(ironRow != null && ironRow.count == 16 && ironRow.key.isEmpty(),
                        "a plain item's stock row did not stay a plain id and count: " + ironRow);

                RemoteRoute route = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
                h.assertTrue(CreateStock.request(freq,
                                List.of(new StockCache.Entry(fluidRow.itemId, 1000, fluidRow.key)), "111",
                                level.getServer(), route, "222", "接收港-测试"),
                        "the terminal's order for 1000 mB was refused");

                parcel[0] = ((PackagerBlockEntity) packager).heldBox;
                ItemStack box = parcel[0];
                h.assertTrue(!box.isEmpty() && BuiltInRegistries.ITEM.getKey(box.getItem()).equals(
                                ResourceLocation.fromNamespaceAndPath("distantstock", "remote_fluid_package")),
                        "the fluid order was not packed as the Distant Stock fluid parcel");
                FluidStack packed = (FluidStack) Class.forName(
                                "com.yision.fluidlogistics.content.logistics.fluidPackage.FluidPackageContentHelper")
                        .getMethod("getSingleContainedFluid", ItemStack.class).invoke(null, box);
                int perPackage = ((Number) Class.forName("com.yision.fluidlogistics.api.packager.PackageResourceTypes")
                        .getMethod("getFluidPerPackage").invoke(null)).intValue();
                int expected = Math.min(1000, perPackage);
                h.assertTrue(!packed.isEmpty()
                                && FluidStack.isSameFluidSameComponents(packed, new FluidStack(Fluids.WATER, expected))
                                && packed.getAmount() == expected,
                        "the parcel holds " + packed + " instead of " + expected + " mB of water");
                h.assertTrue("111".equals(PackageItem.getAddress(box)),
                        "the fluid parcel lost its pre-crossing address");
                h.assertTrue("222".equals(RemoteRouteData.homeAddress(box))
                                && "接收港-测试".equals(RemoteRouteData.receivingAddress(box)),
                        "the fluid parcel lost its Distant Stock route");
                h.assertTrue(tank.getFluidInTank(0).getAmount() == filled - 1000,
                        "1000 mB were ordered and the tank now holds " + tank.getFluidInTank(0).getAmount() + " mB");
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            } finally {
                if (PackageItem.hasOrderData(parcel[0])) {
                    orderDirectory.consume(PackageItem.getOrderId(parcel[0]));
                }
                LogisticallyLinkedBehaviour.remove(link.behaviour);
                LogisticallyLinkedBehaviour.remove(itemLink.behaviour);
                com.simibubi.create.Create.LOGISTICS.logisticsNetworks.remove(freq, logistics);
            }
            h.succeed();
        });
    }

    private static PackagerLinkBlockEntity stockLink(GameTestHelper h, BlockState state, BlockPos pos) {
        h.getLevel().setBlock(pos, state, 3);
        return (PackagerLinkBlockEntity) h.getLevel().getBlockEntity(pos);
    }

    private static void joinNetwork(LogisticsNetwork network, PackagerLinkBlockEntity link, UUID freq,
                                    Level level, BlockPos pos) {
        LogisticallyLinkedBehaviour.remove(link.behaviour);
        link.behaviour.freqId = freq;
        network.loadedLinks.add(GlobalPos.of(level.dimension(), pos));
        LogisticallyLinkedBehaviour.keepAlive(link.behaviour);
    }

    /**
     * What BlockItem.place does to a remote packager, without the hand and the sound: facing up, so
     * at what is under it, and in whichever mode that calls for.
     */
    private static void placeRemotePackager(GameTestHelper h, BlockPos pos) {
        var level = h.getLevel();
        BlockState state = ModBlocks.REMOTE_PACKAGER.get().withFluidMode(ModBlocks.REMOTE_PACKAGER.get()
                .defaultBlockState().setValue(PackagerBlock.FACING, Direction.UP), level, pos);
        level.setBlock(pos, state, 3);
    }

    private static PackagingRequest request(int id) {
        return PackagingRequest.create(new ItemStack(Items.IRON_INGOT), 1, "fluid-test", 0,
                new MutableBoolean(true), 0, id, PackageOrderWithCrafts.simple(List.of()));
    }
}
