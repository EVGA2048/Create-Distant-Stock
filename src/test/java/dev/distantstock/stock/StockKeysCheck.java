package dev.distantstock.stock;

import com.simibubi.create.content.logistics.packager.InventorySummary;
import dev.distantstock.link.LinkQueues;
import dev.distantstock.link.PackageCodec;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.LoadingModList;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** Offline checks for stack-key handling, runnable with ./gradlew verifyStockKeys. */
public final class StockKeysCheck {
    public static void main(String[] args) throws Exception {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        ModList modList = ModList.of(List.of(), List.of());
        var indexedMods = ModList.class.getDeclaredField("indexedMods");
        indexedMods.setAccessible(true);
        indexedMods.set(modList, Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

        ItemStack plain = new ItemStack(Items.STONE, 64);
        require(StockKeys.mayOmitKey(plain), "a plain stack must not need a key");
        require(StockKeys.rowKey(plain, registries).isEmpty(), "a plain stack was given a row key");
        require(StockKeys.line(plain, 32, registries).keyNbt().isEmpty(),
                "a plain stack was given a wire key");

        ItemStack named = new ItemStack(Items.STONE, 16);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("marked stone"));
        require(!StockKeys.encode(named, registries).isEmpty(), "a named stack did not encode");
        require(ItemStack.isSameItemSameComponents(named, StockKeys.rowKey(named, registries)),
                "a stock row lost the components that set it apart");
        LinkQueues.Line namedLine = StockKeys.line(named, 4, registries);
        require(namedLine != null && !namedLine.keyNbt().isEmpty(),
                "an order for a component stack dropped its key");
        StockCache.Entry namedEntry = StockKeys.entry(namedLine, registries);
        InventorySummary plainOnly = new InventorySummary();
        plainOnly.add(new ItemStack(Items.STONE), 64);
        require(!CreateStock.canFulfillExact(plainOnly, List.of(namedEntry)),
                "plain stone fulfilled an order for named stone");

        Random random = new Random(42);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            text.append((char) ('a' + random.nextInt(26)));
        }
        ItemStack oversized = new ItemStack(Items.STONE, 8);
        oversized.set(DataComponents.CUSTOM_NAME, Component.literal(text.toString()));
        require(PackageCodec.encode(oversized, registries).length() > StockKeys.MAX_CHARS,
                "test setup: oversized key did not exceed MAX_CHARS");
        require(StockKeys.encode(oversized, registries).isEmpty(),
                "an oversized key was sent on the wire");
        ItemStack oversizedRow = StockKeys.rowKey(oversized, registries);
        require(!oversizedRow.isEmpty() && ItemStack.isSameItemSameComponents(oversized, oversizedRow),
                "an oversized key degraded its stock row into a plain item");
        require(!CreateStock.canFulfillExact(plainOnly,
                        List.of(new StockCache.Entry("minecraft:stone", 8, oversizedRow))),
                "plain stone passed the stock check for an oversized component order");
        require(StockKeys.stockLine(new StockCache.Entry("minecraft:stone", 8, oversizedRow), registries) == null,
                "an oversized component row was advertised on the wire as a plain item");
        require(StockKeys.line(oversized, 1, registries) == null,
                "an oversized component filter ordered the plain item instead");

        System.out.println("StockKeys checks PASSED: plain, component and oversized stacks keep distinct keys.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
