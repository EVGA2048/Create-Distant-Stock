package dev.distantstock.link;

import dev.distantstock.routing.DockGroupDirectory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

public final class LinkQueues {
    public static final class Order {
        public final UUID freq;
        public final String address;
        public final String from;
        public final UUID receivingDockGroupId;
        public final UUID correlationId;
        public final UUID childOrderId;
        public final List<Line> items;

        public Order(UUID freq, String address, List<Line> items) {
            this(freq, address, items, "");
        }

        public Order(UUID freq, String address, List<Line> items, String from) {
            this(freq, address, items, from, DockGroupDirectory.DEFAULT_GROUP_ID,
                    UUID.randomUUID(), UUID.randomUUID());
        }

        public Order(UUID freq, String address, List<Line> items, String from, UUID receivingDockGroupId,
                     UUID correlationId, UUID childOrderId) {
            this.freq = freq;
            this.address = address == null ? "" : address;
            this.from = from == null ? "" : from;
            this.receivingDockGroupId = receivingDockGroupId == null
                    ? DockGroupDirectory.DEFAULT_GROUP_ID : receivingDockGroupId;
            this.correlationId = correlationId == null ? UUID.randomUUID() : correlationId;
            this.childOrderId = childOrderId == null ? UUID.randomUUID() : childOrderId;
            this.items = List.copyOf(items);
        }
    }

    /**
     * One ordered item. {@code keyNbt} is the stack to order as {@link PackageCodec} writes it, for
     * an item whose components matter; empty otherwise. See {@link dev.distantstock.stock.StockKeys}.
     */
    public record Line(String itemId, int count, String keyNbt) {
        public Line {
            keyNbt = keyNbt == null ? "" : keyNbt;
        }

        public Line(String itemId, int count) {
            this(itemId, count, "");
        }
    }

    public static final class Parcel {
        public final String nbt;
        public final String address;
        public final String to;
        public final UUID receivingDockGroupId;
        public int tries;

        public Parcel(String nbt, String address) {
            this(nbt, address, "", DockGroupDirectory.DEFAULT_GROUP_ID);
        }

        public Parcel(String nbt, String address, String to) {
            this(nbt, address, to, DockGroupDirectory.DEFAULT_GROUP_ID);
        }

        public Parcel(String nbt, String address, String to, UUID receivingDockGroupId) {
            this.nbt = nbt;
            this.address = address == null ? "" : address;
            this.to = to == null ? "" : to;
            this.receivingDockGroupId = receivingDockGroupId == null
                    ? DockGroupDirectory.DEFAULT_GROUP_ID : receivingDockGroupId;
        }
    }

    public enum PackResult {
        SUCCESS, NO_STOCK, UNLOADED
    }

    private static final ConcurrentLinkedQueue<Order> IN_ORDERS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Order> OUT_ORDERS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Parcel> IN_PACK = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Parcel> OUT_PACK = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger IN_FLIGHT = new AtomicInteger();
    private static final java.util.concurrent.ConcurrentHashMap<UUID, PackResult> LAST_PACK =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static final int CAP = 64;

    /**
     * Empties every queue. Called when the server stops.
     *
     * <p>These are static fields and nothing else empties them, so an order or a parcel left in
     * flight at shutdown would be handed to the next world loaded in this client — where the
     * default dock group has the same id, so it would be delivered there, to whoever is standing
     * near a dock, as a parcel nobody sent.
     */
    public static void clear() {
        IN_ORDERS.clear();
        OUT_ORDERS.clear();
        IN_PACK.clear();
        OUT_PACK.clear();
        IN_FLIGHT.set(0);
        LAST_PACK.clear();
    }

    public static boolean offerInboundOrder(Order order) {
        if (IN_ORDERS.size() >= CAP) {
            return false;
        }
        IN_ORDERS.add(order);
        return true;
    }

    public static boolean offerOutboundOrder(Order order) {
        if (OUT_ORDERS.size() >= CAP) {
            return false;
        }
        OUT_ORDERS.add(order);
        return true;
    }

    public static boolean offerInboundPackage(Parcel p) {
        if (IN_PACK.size() >= CAP) {
            return false;
        }
        IN_PACK.add(p);
        return true;
    }

    public static boolean offerOutboundPackage(Parcel p) {
        if (OUT_PACK.size() >= CAP) {
            return false;
        }
        OUT_PACK.add(p);
        IN_FLIGHT.incrementAndGet();
        return true;
    }

    public static Order pollInboundOrder() {
        return IN_ORDERS.poll();
    }

    public static Order pollOutboundOrder() {
        return OUT_ORDERS.poll();
    }

    public static Parcel pollInboundPackage() {
        return IN_PACK.poll();
    }

    public static Parcel pollOutboundPackage() {
        return OUT_PACK.poll();
    }

    public static void requeueInbound(Parcel p) {
        if (IN_PACK.size() < CAP) {
            IN_PACK.add(p);
        }
    }

    public static void requeueOutbound(Parcel p) {
        p.tries++;
        if (p.tries < 8 && OUT_PACK.size() < CAP) {
            OUT_PACK.add(p);
        } else {
            landed();
        }
    }

    public static void landed() {
        IN_FLIGHT.updateAndGet(n -> Math.max(0, n - 1));
    }

    public static int orderDepth() {
        return IN_ORDERS.size() + OUT_ORDERS.size();
    }

    public static int packageDepth() {
        return IN_PACK.size() + OUT_PACK.size();
    }

    public static int inFlight() {
        return IN_FLIGHT.get();
    }

    public static void lastPack(UUID freq, PackResult result) {
        if (freq != null) {
            LAST_PACK.put(freq, result);
        }
    }

    public static PackResult lastPack(UUID freq) {
        return freq == null ? null : LAST_PACK.get(freq);
    }

    public static List<Order> peekOutboundOrders() {
        return new ArrayList<>(OUT_ORDERS);
    }

    private LinkQueues() {
    }
}
