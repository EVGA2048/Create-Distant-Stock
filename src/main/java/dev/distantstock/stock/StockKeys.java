package dev.distantstock.stock;

import dev.distantstock.link.LinkQueues;
import dev.distantstock.link.PackageCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * A stock entry's key as it travels: between servers, or between a client and its server.
 *
 * <p>An order line has always been an item id and a count. That is not enough for an item whose
 * components are what is being ordered: every fluid FluidLogistics stocks is the same compressed
 * tank, told apart only by what is inside it. {@link LinkQueues.Line#keyNbt()} carries that stack
 * the way {@link PackageCodec} writes a parcel, and is empty for every plain item.
 *
 * <p>Only registries are read here, and those do not change while a server is up. The legacy HTTP
 * link calls these off the server thread.
 */
public final class StockKeys {
    private static final Logger LOG = LogManager.getLogger();

    /** One key is a single item with its components. A longer one is not worth its place on the wire. */
    public static final int MAX_CHARS = 1024;

    /**
     * The running server's registries, or null when no server is up. The legacy HTTP link asks for
     * them off the server thread, where the Transerver bridge has no server to hand out.
     */
    public static HolderLookup.Provider liveRegistries() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.registryAccess();
    }

    /** The key for the wire: empty when the stack needs none, or when it will not fit. */
    public static String encode(ItemStack key, HolderLookup.Provider registries) {
        if (key == null || key.isEmpty() || key.isComponentsPatchEmpty() || registries == null) {
            return "";
        }
        String encoded = PackageCodec.encode(key.getCount() == 1 ? key : key.copyWithCount(1), registries);
        return encoded.length() > MAX_CHARS ? "" : encoded;
    }

    /**
     * The key a stock row keeps: the row's stack when its components are what tell it from other
     * rows of the same item, and only while that fits the wire. A row with more in it than fits is
     * listed by its id alone, as every row was before keys existed.
     */
    public static ItemStack rowKey(ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty() || stack.isComponentsPatchEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack key = stack.getCount() == 1 ? stack : stack.copyWithCount(1);
        return encode(key, registries).isEmpty() ? ItemStack.EMPTY : key;
    }

    /**
     * The stack a wire key describes, or EMPTY when it cannot be read: it does not decode, it is a
     * plain item after all, or it names an item other than the one its line says.
     */
    public static ItemStack decode(String encoded, String itemId, HolderLookup.Provider registries) {
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_CHARS || registries == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = PackageCodec.decode(encoded, registries);
        if (stack.isEmpty() || stack.isComponentsPatchEmpty() || itemId == null
                || !itemId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
            return ItemStack.EMPTY;
        }
        return stack.copyWithCount(1);
    }

    /**
     * The stock entry one wire line describes, or null for a line whose key cannot be read here.
     * That line is not the plain item either — the key is what sets it apart — so it is dropped
     * rather than handed on as one.
     */
    public static StockCache.Entry entry(LinkQueues.Line line, HolderLookup.Provider registries) {
        ItemStack key = decode(line.keyNbt(), line.itemId(), registries);
        if (key.isEmpty() && !line.keyNbt().isEmpty()) {
            return null;
        }
        return new StockCache.Entry(line.itemId(), line.count(), key);
    }

    /**
     * The line that orders one stack the way the warehouse counts it: a fluid by the form its
     * summary is kept in, whatever amount the tank item offered here holds; an ordinary item by id.
     *
     * <p>Null for a fluid whose key does not fit the wire. Without it the line would order the bare
     * tank item rather than the fluid, and a warehouse that keeps empty ones would send those.
     */
    public static LinkQueues.Line line(ItemStack stack, int count, HolderLookup.Provider registries) {
        ItemStack key = requestKey(stack);
        if (key.isEmpty()) {
            return new LinkQueues.Line(id(stack), count, "");
        }
        String encoded = encode(key, registries);
        if (encoded.isEmpty()) {
            LOG.warn("[DistantStock/Key] {} is not ordered: its key does not fit the wire", id(stack));
            return null;
        }
        // FluidLogistics 1.3.3 keys a fluid by an item of its own, not by the tank it was offered in.
        return new LinkQueues.Line(id(key), count, encoded);
    }

    /** FluidLogistics' key for a stack it stocks as a fluid; EMPTY for an ordinary item. */
    public static ItemStack requestKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()
                || !net.neoforged.fml.ModList.get().isLoaded("fluidlogistics")) {
            return ItemStack.EMPTY;
        }
        return dev.distantstock.compat.fluidlogistics.FluidLogisticsCompat.requestKey(stack);
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private StockKeys() {
    }
}
