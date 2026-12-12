package dev.distantstock.link;

import dev.distantstock.routing.RemoteNetworkId;
import dev.distantstock.stock.StockKeys;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class StockWireCodec {
    private static final int QUERY_MAGIC = 0x44535351;
    private static final int RESULT_MAGIC = 0x44535352;
    /** 3 carries an item key on a line that needs one; 2 carries the page cursor; 1 is one frame. */
    public static final int VERSION = 3;
    public static final int VERSION_WITH_PAGES = 2;
    /** Each Router message is deliberately small, even when a warehouse has thousands of SKUs. */
    public static final int PAGE_ITEMS = 128;
    public static final int MAX_PAGES = 256;
    public static final int MAX_BYTES = 48 * 1024;

    public record Query(UUID queryId, RemoteNetworkId networkId, int page) {
        public Query(UUID queryId, RemoteNetworkId networkId) { this(queryId, networkId, 0); }
        public Query {
            if (page < 0 || page >= MAX_PAGES) throw new IllegalArgumentException("Invalid stock page");
        }
    }

    public record Result(UUID queryId, RemoteNetworkId networkId, int page, int totalPages,
                         List<LinkQueues.Line> items) {
        public Result(UUID queryId, RemoteNetworkId networkId, List<LinkQueues.Line> items) {
            this(queryId, networkId, 0, 1, items);
        }
        public Result {
            items = List.copyOf(items);
            if (page < 0 || totalPages < 1 || totalPages > MAX_PAGES || page >= totalPages
                    || items.size() > PAGE_ITEMS) throw new IllegalArgumentException("Invalid stock result page");
        }
    }

    public static byte[] encodeQuery(Query query) throws IOException {
        return encodeQuery(query, VERSION);
    }

    /** A peer on a build before item keys refuses a query frame it does not know; ask in the one it does. */
    public static byte[] encodeQuery(Query query, int version) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(QUERY_MAGIC);
        out.writeInt(version);
        uuid(out, query.queryId());
        network(out, query.networkId());
        if (version >= VERSION_WITH_PAGES) {
            out.writeInt(query.page());
        }
        return bytes.toByteArray();
    }

    public static Query decodeQuery(byte[] payload) throws IOException {
        DataInputStream in = input(payload, 16 * 1024);
        int magic = in.readInt();
        int version = in.readInt();
        if (magic != QUERY_MAGIC || version < 1 || version > VERSION) {
            throw new IOException("Unsupported stock query");
        }
        UUID id = uuid(in);
        RemoteNetworkId network = network(in);
        Query query = new Query(id, network, version >= VERSION_WITH_PAGES ? in.readInt() : 0);
        end(in);
        return query;
    }

    public static byte[] encodeResult(Result result) throws IOException {
        return encodeResult(result, VERSION);
    }

    /** Reply in the version the query was asked in. */
    public static byte[] encodeResult(Result result, int version) throws IOException {
        return encodeResultVersion(result, version);
    }

    /** Reply safely to old v1 queries still queued during an upgrade, without huge frames. */
    public static byte[] encodeLegacyResult(Result result) throws IOException {
        return encodeResultVersion(result, 1);
    }

    public static int queryVersion(byte[] payload) throws IOException {
        DataInputStream in = input(payload, 16 * 1024);
        if (in.readInt() != QUERY_MAGIC) throw new IOException("Unsupported stock query");
        int version = in.readInt();
        if (version < 1 || version > VERSION) throw new IOException("Unsupported stock query version");
        return version;
    }

    static List<List<LinkQueues.Line>> paginate(List<LinkQueues.Line> items, RemoteNetworkId network)
            throws IOException {
        List<List<LinkQueues.Line>> pages = new ArrayList<>();
        List<LinkQueues.Line> current = new ArrayList<>();
        int headerBytes = resultHeaderBytes(VERSION, network);
        int currentBytes = headerBytes;
        for (LinkQueues.Line line : items) {
            int lineBytes = lineBytes(line, VERSION);
            if (headerBytes + lineBytes > MAX_BYTES) {
                throw new IOException("Stock line exceeds wire limit");
            }
            if (!current.isEmpty()
                    && (current.size() >= PAGE_ITEMS || currentBytes + lineBytes > MAX_BYTES)) {
                pages.add(List.copyOf(current));
                current = new ArrayList<>();
                currentBytes = headerBytes;
            }
            current.add(line);
            currentBytes += lineBytes;
        }
        if (!current.isEmpty()) {
            pages.add(List.copyOf(current));
        }
        return pages;
    }

    private static int resultHeaderBytes(int version, RemoteNetworkId network) {
        return Integer.BYTES * 3 + 16
                + 16 + 16 + textBytes(network.dimensionId()) + 16
                + (version >= VERSION_WITH_PAGES ? Integer.BYTES * 2 : 0);
    }

    private static int lineBytes(LinkQueues.Line line, int version) throws IOException {
        int itemBytes = textBytes(line.itemId());
        if (itemBytes - Integer.BYTES > 256) {
            throw new IOException("Stock text exceeds limit");
        }
        int bytes = itemBytes + Integer.BYTES;
        if (version >= VERSION) {
            bytes += Byte.BYTES;
            if (!line.keyNbt().isEmpty()) {
                int keyBytes = textBytes(line.keyNbt());
                if (keyBytes - Integer.BYTES > StockKeys.MAX_CHARS) {
                    throw new IOException("Stock text exceeds limit");
                }
                bytes += keyBytes;
            }
        }
        return bytes;
    }

    private static int textBytes(String value) {
        return Integer.BYTES + value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static byte[] encodeResultVersion(Result result, int version) throws IOException {
        if (result.items().size() > PAGE_ITEMS) {
            throw new IOException("Stock result has too many items");
        }
        byte[] payload = encode(result, version, version >= VERSION);
        if (payload.length > MAX_BYTES) {
            throw new IOException("Stock result exceeds wire limit");
        }
        return payload;
    }

    private static byte[] encode(Result result, int version, boolean withKeys) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(RESULT_MAGIC);
        out.writeInt(version);
        uuid(out, result.queryId());
        network(out, result.networkId());
        if (version >= VERSION_WITH_PAGES) {
            out.writeInt(result.page());
            out.writeInt(result.totalPages());
        }
        List<LinkQueues.Line> lines = new ArrayList<>(result.items().size());
        for (LinkQueues.Line line : result.items()) {
            // A peer on an older build has nowhere to put the key, and could not pack the row without it.
            if (!withKeys && !line.keyNbt().isEmpty()) continue;
            lines.add(line);
        }
        out.writeInt(lines.size());
        for (LinkQueues.Line line : lines) {
            text(out, line.itemId(), 256);
            out.writeInt(line.count());
            if (version >= VERSION) {
                boolean hasKey = !line.keyNbt().isEmpty();
                out.writeBoolean(hasKey);
                if (hasKey) {
                    text(out, line.keyNbt(), StockKeys.MAX_CHARS);
                }
            }
        }
        return bytes.toByteArray();
    }

    public static Result decodeResult(byte[] payload) throws IOException {
        DataInputStream in = input(payload, 1024 * 1024);
        int magic = in.readInt();
        int version = in.readInt();
        if (magic != RESULT_MAGIC || version < 1 || version > VERSION) {
            throw new IOException("Unsupported stock result");
        }
        UUID queryId = uuid(in);
        RemoteNetworkId networkId = network(in);
        int page = version >= VERSION_WITH_PAGES ? in.readInt() : 0;
        int pages = version >= VERSION_WITH_PAGES ? in.readInt() : 1;
        int size = in.readInt();
        if (size < 0 || size > (version == 1 ? 4096 : PAGE_ITEMS)) {
            throw new IOException("Stock result item count is invalid");
        }
        List<LinkQueues.Line> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String item = text(in, 256);
            int count = in.readInt();
            if (count < 0) {
                throw new IOException("Stock count is invalid");
            }
            String keyNbt = "";
            if (version >= VERSION && in.readBoolean()) {
                keyNbt = text(in, StockKeys.MAX_CHARS);
            }
            items.add(new LinkQueues.Line(item, count, keyNbt));
        }
        end(in);
        if (version == 1 && size > PAGE_ITEMS) {
            // Old peers used one large result. Keep reading it but bound the visible snapshot.
            return new Result(queryId, networkId, 0, 1, items.subList(0, PAGE_ITEMS));
        }
        return new Result(queryId, networkId, page, pages, items);
    }

    private static void network(DataOutputStream out, RemoteNetworkId id) throws IOException {
        uuid(out, id.nodeId());
        uuid(out, id.worldId());
        text(out, id.dimensionId(), 256);
        uuid(out, id.createFrequency());
    }

    private static RemoteNetworkId network(DataInputStream in) throws IOException {
        return new RemoteNetworkId(1, uuid(in), uuid(in), text(in, 256), uuid(in));
    }

    private static DataInputStream input(byte[] payload, int max) throws IOException {
        if (payload == null || payload.length < 8 || payload.length > max) {
            throw new IOException("Stock payload size is invalid");
        }
        return new DataInputStream(new ByteArrayInputStream(payload));
    }

    private static void text(DataOutputStream out, String value, int max) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > max) {
            throw new IOException("Stock text exceeds limit");
        }
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String text(DataInputStream in, int max) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > max) {
            throw new IOException("Stock text length is invalid");
        }
        byte[] bytes = in.readNBytes(size);
        if (bytes.length != size) {
            throw new IOException("Unexpected end of stock payload");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void end(DataInputStream in) throws IOException {
        if (in.available() != 0) {
            throw new IOException("Stock payload contains trailing data");
        }
    }

    private StockWireCodec() {
    }
}
