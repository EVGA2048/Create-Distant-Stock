package dev.distantstock.link;

import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import dev.distantstock.routing.DockSelection;
import dev.distantstock.routing.RemoteNetworkId;
import dev.distantstock.routing.RemoteRoute;
import dev.distantstock.routing.RouteResolution;
import java.util.Optional;
import java.util.List;
import dev.distantstock.stock.NetworkDirectory;

/** Dependency-free protocol checks, runnable with ./gradlew verifyWireCodec. */
public final class PackageDispatchCodecCheck {
    public static void main(String[] args) throws Exception {
        UUID parcelId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        PayloadManifest manifest = new PayloadManifest(
                List.of("minecraft:iron_ingot", "create:precision_mechanism"),
                List.of("minecraft:custom_name"));
        PackageDispatchCodec.Dispatch original = PackageDispatchCodec.create(
                parcelId, groupId, "工厂 A / 收货", manifest, "H4sIAAAAAAAA/test-payload");
        byte[] encoded = PackageDispatchCodec.encode(original);
        PackageDispatchCodec.Dispatch decoded = PackageDispatchCodec.decode(encoded);

        require(decoded.parcelId().equals(parcelId), "parcel ID changed");
        require(decoded.receivingDockGroupId().equals(groupId), "dock group changed");
        require(decoded.address().equals(original.address()), "UTF-8 address changed");
        require(decoded.encodedPackage().equals(original.encodedPackage()), "package changed");
        require(decoded.manifest().equals(manifest), "payload manifest changed");

        byte[] corrupt = Arrays.copyOf(encoded, encoded.length);
        corrupt[corrupt.length / 2] ^= 0x20;
        rejects(corrupt, "corrupt payload was accepted");

        byte[] trailing = Arrays.copyOf(encoded, encoded.length + 1);
        rejects(trailing, "trailing data was accepted");

        byte[] wrongMagic = Arrays.copyOf(encoded, encoded.length);
        wrongMagic[0] ^= 0x01;
        rejects(wrongMagic, "wrong magic was accepted");

        RemoteNetworkId network = new RemoteNetworkId(1, UUID.randomUUID(), UUID.randomUUID(),
                "minecraft:overworld", UUID.randomUUID());
        OrderRequestCodec.Request order = new OrderRequestCodec.Request(network, groupId,
                UUID.randomUUID(), UUID.randomUUID(), "装配线", List.of(
                new LinkQueues.Line("minecraft:iron_ingot", 64),
                new LinkQueues.Line("create:precision_mechanism", 3)));
        byte[] orderBytes = OrderRequestCodec.encode(order);
        require(OrderRequestCodec.decode(orderBytes).equals(order), "order request changed during round trip");
        byte[] orderTrailing = Arrays.copyOf(orderBytes, orderBytes.length + 1);
        rejectsOrder(orderTrailing, "order trailing data was accepted");

        // 第二个地址跟着订单过海，所以它也必须原样回来。
        OrderRequestCodec.Request twoAddresses = new OrderRequestCodec.Request(network, groupId,
                UUID.randomUUID(), UUID.randomUUID(), "甲站发货口", "甲站收货口", List.of(
                new LinkQueues.Line("minecraft:iron_ingot", 8)));
        require(OrderRequestCodec.decode(OrderRequestCodec.encode(twoAddresses)).equals(twoAddresses),
                "order request lost its second address");
        // 空的本端地址是常事（货不过海），往返之后不能变成别的什么东西。
        require(OrderRequestCodec.decode(OrderRequestCodec.encode(order)).homeAddress().isEmpty(),
                "an order that named no home address came back with one");
        UUID thirdNode = UUID.randomUUID();
        UUID orderScope = UUID.randomUUID();
        OrderRequestCodec.Request threeNodeOrder = new OrderRequestCodec.Request(
                network, orderScope, groupId, thirdNode, UUID.randomUUID(), UUID.randomUUID(),
                "乙服打包地址", "丙服落地地址",
                List.of(new LinkQueues.Line("minecraft:copper_ingot", 12)));
        OrderRequestCodec.Request threeNodeDecoded =
                OrderRequestCodec.decode(OrderRequestCodec.encode(threeNodeOrder));
        require(threeNodeDecoded.equals(threeNodeOrder),
                "a version 4 order changed during round trip");
        require(thirdNode.equals(threeNodeDecoded.destinationNodeId()),
                "an A -> B -> C order lost node C");
        require(orderScope.equals(threeNodeDecoded.distantNetworkId()),
                "an A -> B -> C order lost its Distant Stock network");
        acceptsVersionOneOrder();
        acceptsVersionTwoOrder();
        acceptsVersionThreeOrder();

        UUID distantNetwork = UUID.randomUUID();
        List<NetworkDirectory.Entry> directory = List.of(
                new NetworkDirectory.Entry(network.createFrequency(), "仓库服", 4, network, false, false,
                        distantNetwork));
        // False for local, because that is what an announcement is: another server's networks,
        // decoded on this side. The flag is not on the wire — the receiver is what makes them
        // remote. False for packable is a fact about the sender and does travel.
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        List<NetworkAnnouncementCodec.Group> groups = List.of(
                new NetworkAnnouncementCodec.Group(groupId, distantNetwork, "乙服仓库", false,
                        owner, true, 3,
                        List.of(new NetworkAnnouncementCodec.Group.Member(member, "Iris_Aria0"))),
                new NetworkAnnouncementCodec.Group(UUID.randomUUID(), distantNetwork, "无主", true,
                        null, false, 0, List.of()));
        byte[] announcement = NetworkAnnouncementCodec.encode(directory, 19.75, 4.25, groups);
        // An empty network must be discoverable without a warehouse or dock row.
        var catalog = List.of(new NetworkAnnouncementCodec.CatalogEntry(UUID.randomUUID(), "VL4 空网络"));
        byte[] catalogBytes = NetworkAnnouncementCodec.encode(List.of(), 20, 1, List.of(), catalog);
        var emptyNetwork = NetworkAnnouncementCodec.decodeAnnouncement(catalogBytes);
        require(emptyNetwork.entries().isEmpty() && emptyNetwork.groups().isEmpty()
                        && emptyNetwork.networks().equals(catalog),
                "empty distant network was not independently advertised");
        require(emptyNetwork.wireVersion() == 6 &&
                        NetworkAnnouncementCodec.decodeAnnouncement(announcement).wireVersion() == 5,
                "receiver cannot distinguish catalog announcements from legacy announcements");
        String revision = NetworkAnnouncementCodec.directoryRevision(List.of(), List.of(), catalog);
        require(revision.equals(NetworkAnnouncementCodec.directoryRevision(List.of(), List.of(), catalog)),
                "unchanged network snapshot needs a stable coalescing generation");
        require(!revision.equals(NetworkAnnouncementCodec.directoryRevision(List.of(), List.of(), List.of())),
                "adding a network must bypass an old pending announcement");
        require(!revision.equals(NetworkAnnouncementCodec.directoryRevision(List.of(), List.of(),
                        List.of(new NetworkAnnouncementCodec.CatalogEntry(catalog.getFirst().id(), "新名字")))),
                "renaming a network must bypass an old pending announcement");
        require(java.nio.ByteBuffer.wrap(announcement).getInt(4) == 5,
                "legacy peers must still receive v5 announcements");
        require(NetworkAnnouncementCodec.decodeAnnouncement(announcement).networks().isEmpty(),
                "v5 announcement inherited a catalog");
        byte[] truncatedCatalog = Arrays.copyOf(catalogBytes, catalogBytes.length - 1);
        try {
            NetworkAnnouncementCodec.decodeAnnouncement(truncatedCatalog);
            throw new AssertionError("truncated catalog accepted");
        } catch (IOException expected) { }
        byte[] duplicateCatalog = NetworkAnnouncementCodec.encode(List.of(), 20, 1, List.of(),
                List.of(catalog.getFirst(), catalog.getFirst()));
        try {
            NetworkAnnouncementCodec.decodeAnnouncement(duplicateCatalog);
            throw new AssertionError("duplicate catalog identity accepted");
        } catch (IOException expected) { }
        List<NetworkDirectory.Entry> readBack = NetworkAnnouncementCodec.decode(announcement);
        require(readBack.size() == 1, "the announcement came back with " + readBack.size() + " networks");
        require(readBack.getFirst().freq().equals(network.createFrequency()),
                "the announcement came back with a different network");
        require(!readBack.getFirst().packable(),
                "a network the sender cannot pack for came back saying it could");
        require(readBack.getFirst().distantNetworkId().equals(distantNetwork),
                "the announcement lost the Distant Stock network membership");
        // The metrics ride in the same payload, so the round trip has to bring those back too —
        // they are what the monitor draws for the other server.
        NetworkAnnouncementCodec.Metrics carried = NetworkAnnouncementCodec.metrics(announcement);
        require(carried.known() && carried.tps() == 19.75 && carried.mspt() == 4.25,
                "the announcement lost the sender's metrics");
        // The dock groups ride in it as well, and they are what a cross-server destination is made
        // of: an id to address, a name to draw, and the member list that decides who may use it.
        List<NetworkAnnouncementCodec.Group> readGroups = NetworkAnnouncementCodec.groups(announcement);
        require(readGroups.equals(groups), "the announcement lost or changed its dock groups: " + readGroups);
        // An ownerless group has to survive as ownerless, or every group an admin made would come
        // back owned by nobody-knows-whom and stop admitting the players it used to.
        require(readGroups.get(1).owner() == null, "an ownerless group came back with an owner");
        byte[] announcementTrailing = Arrays.copyOf(announcement, announcement.length + 1);
        try {
            NetworkAnnouncementCodec.decode(announcementTrailing);
            throw new AssertionError("announcement trailing data was accepted");
        } catch (IOException expected) {
        }
        // A version 2 payload — no group section, no "can pack" — still has to read, because the
        // other server is not obliged to be upgraded in the same minute. What it must not do is
        // leave the previous payload's groups lying in the codec's slot: a caller that reads them
        // without decoding would hand the last peer's destinations to this one.
        NetworkAnnouncementCodec.groups(announcement);
        NetworkAnnouncementCodec.decode(announcementVersionTwo(directory, 12.5, 3.5));
        require(NetworkAnnouncementCodec.groups(
                announcementVersionTwo(directory, 12.5, 3.5)).isEmpty(),
                "an older payload inherited the dock groups of the payload before it");
        require(NetworkAnnouncementCodec.metrics(
                announcementVersionTwo(directory, 12.5, 3.5)).tps() == 12.5,
                "a version 2 payload lost its metrics");

        // Version 3 knew groups and packability but did not know Distant Stock network scopes.
        // Every such row must land in the hidden legacy scope rather than disappear.
        byte[] v3 = announcementVersionThree(directory, owner, member, groupId);
        List<NetworkDirectory.Entry> v3Networks = NetworkAnnouncementCodec.decode(v3);
        require(v3Networks.getFirst().distantNetworkId().equals(
                        dev.distantstock.routing.DistantNetworkDirectory.LEGACY_NETWORK_ID),
                "a version 3 network did not migrate into the legacy Distant Stock network");
        List<NetworkAnnouncementCodec.Group> v3Groups = NetworkAnnouncementCodec.groups(v3);
        require(v3Groups.size() == 1
                        && v3Groups.getFirst().distantNetworkId().equals(
                        dev.distantstock.routing.DistantNetworkDirectory.LEGACY_NETWORK_ID)
                        && v3Groups.getFirst().listed(),
                "a version 3 receiving address did not migrate into the public legacy scope");

        UUID joinRequestId = UUID.randomUUID();
        DistantNetworkJoinCodec.Request joinRequest = new DistantNetworkJoinCodec.Request(
                joinRequestId, "1F2A-5B7G", network);
        require(DistantNetworkJoinCodec.decodeRequest(
                        DistantNetworkJoinCodec.encodeRequest(joinRequest)).equals(joinRequest),
                "Distant Stock network join request changed during round trip");
        DistantNetworkJoinCodec.Accept joinAccept = new DistantNetworkJoinCodec.Accept(
                joinRequestId, distantNetwork, "Nexus", network.nodeId(), network);
        require(DistantNetworkJoinCodec.decodeAccept(
                        DistantNetworkJoinCodec.encodeAccept(joinAccept)).equals(joinAccept),
                "Distant Stock network join acceptance changed during round trip");

        // A peer leaving a Distant Stock network must replace, not merge with, its previous
        // membership. This is what makes the next announcement after /leave authoritative.
        String membershipPeer = network.nodeId().toString();
        NetworkDirectory.Entry inNexus = new NetworkDirectory.Entry(network.createFrequency(),
                "仓库服", 4, network, false, true, distantNetwork);
        NetworkDirectory.replacePeer(membershipPeer, List.of(inNexus));
        require(NetworkDirectory.find(network).map(NetworkDirectory.Entry::distantNetworkId)
                        .filter(distantNetwork::equals).isPresent(),
                "the peer's Distant Stock membership was not published");
        NetworkDirectory.Entry backToLegacy = new NetworkDirectory.Entry(network.createFrequency(),
                "仓库服", 4, network, false, true,
                dev.distantstock.routing.DistantNetworkDirectory.LEGACY_NETWORK_ID);
        NetworkDirectory.replacePeer(membershipPeer, List.of(backToLegacy));
        require(NetworkDirectory.find(network).map(NetworkDirectory.Entry::distantNetworkId)
                        .filter(dev.distantstock.routing.DistantNetworkDirectory.LEGACY_NETWORK_ID::equals)
                        .isPresent(),
                "a peer leaving its Distant Stock network left a stale membership snapshot");
        NetworkDirectory.replacePeer(membershipPeer, List.of());

        StockWireCodec.Query stockQuery = new StockWireCodec.Query(UUID.randomUUID(), network);
        require(StockWireCodec.decodeQuery(StockWireCodec.encodeQuery(stockQuery)).equals(stockQuery),
                "stock query changed during round trip");
        StockWireCodec.Result stockResult = new StockWireCodec.Result(stockQuery.queryId(), network, List.of(
                new LinkQueues.Line("minecraft:iron_ingot", 512),
                new LinkQueues.Line("create:brass_ingot", 32)));
        byte[] stockBytes = StockWireCodec.encodeResult(stockResult);
        require(StockWireCodec.decodeResult(stockBytes).equals(stockResult),
                "stock result changed during round trip");
        byte[] legacyStock = StockWireCodec.encodeLegacyResult(stockResult);
        require(java.nio.ByteBuffer.wrap(legacyStock).getInt(4) == 1
                        && StockWireCodec.decodeResult(legacyStock).equals(stockResult),
                "old v1 stock results are no longer readable during rolling upgrade");

        // A line can carry the ordered stack itself, next to its id, for an item whose components
        // tell it apart from other stacks of the same item.
        String tankItem = "fluidlogistics:compressed_storage_tank";
        String waterKey = "d2F0ZXIga2V5";
        String lavaKey = "bGF2YSBrZXk=";
        OrderRequestCodec.Request keyedOrder = new OrderRequestCodec.Request(network, groupId,
                UUID.randomUUID(), UUID.randomUUID(), "装配线", List.of(
                new LinkQueues.Line(tankItem, 1000, waterKey),
                new LinkQueues.Line(tankItem, 500, lavaKey),
                new LinkQueues.Line("minecraft:iron_ingot", 64)));
        byte[] keyedBytes = OrderRequestCodec.encode(keyedOrder);
        require(java.nio.ByteBuffer.wrap(keyedBytes).getInt(4) == 6
                        && OrderRequestCodec.decode(keyedBytes).equals(keyedOrder),
                "an order with a keyed line did not survive a version 6 round trip");
        require(java.nio.ByteBuffer.wrap(orderBytes).getInt(4) == 5,
                "an order without a keyed line stopped being written in the version every peer reads");
        OrderRequestCodec.Request downgraded = OrderRequestCodec.decode(
                OrderRequestCodec.encode(keyedOrder, 5));
        require(downgraded.lines().equals(List.of(new LinkQueues.Line(tankItem, 1000),
                        new LinkQueues.Line(tankItem, 500),
                        new LinkQueues.Line("minecraft:iron_ingot", 64))),
                "a version 5 order still carried a line key");
        rejectsOrder(OrderRequestCodec.encode(keyedOrder, 7),
                "an order request from a newer build was accepted");

        StockWireCodec.Result keyedStock = new StockWireCodec.Result(UUID.randomUUID(), network, List.of(
                new LinkQueues.Line(tankItem, 64000, waterKey),
                new LinkQueues.Line(tankItem, 1000, lavaKey),
                new LinkQueues.Line("minecraft:iron_ingot", 512)));
        byte[] keyedStockBytes = StockWireCodec.encodeResult(keyedStock);
        require(java.nio.ByteBuffer.wrap(keyedStockBytes).getInt(4) == 3
                        && StockWireCodec.decodeResult(keyedStockBytes).equals(keyedStock),
                "a stock page with keyed lines did not survive a version 3 round trip");
        require(java.nio.ByteBuffer.wrap(StockWireCodec.encodeQuery(stockQuery)).getInt(4) == 3
                        && java.nio.ByteBuffer.wrap(stockBytes).getInt(4) == 3,
                "stock frames are no longer written in the newest version");
        // A peer that has not announced item keys is asked in version 2, and the reply leaves out
        // the lines it could not pack.
        byte[] pagedQuery = StockWireCodec.encodeQuery(stockQuery, StockWireCodec.VERSION_WITH_PAGES);
        require(java.nio.ByteBuffer.wrap(pagedQuery).getInt(4) == 2
                        && StockWireCodec.queryVersion(pagedQuery) == 2
                        && StockWireCodec.decodeQuery(pagedQuery).equals(stockQuery),
                "a version 2 stock query is no longer written or read");
        StockWireCodec.Result oldPeerStock = StockWireCodec.decodeResult(
                StockWireCodec.encodeResult(keyedStock, StockWireCodec.VERSION_WITH_PAGES));
        require(oldPeerStock.items().equals(List.of(new LinkQueues.Line("minecraft:iron_ingot", 512))),
                "a version 2 stock reply still carried a keyed line");
        // Keyed rows that do not fit one Router message must be split across pages, never stripped
        // of their keys to squeeze into a single frame.
        String longKey = "k".repeat(dev.distantstock.stock.StockKeys.MAX_CHARS);
        var heavy = new java.util.ArrayList<LinkQueues.Line>();
        for (int i = 0; i < StockWireCodec.PAGE_ITEMS - 1; i++) {
            heavy.add(new LinkQueues.Line("minecraft:stone", i + 1, longKey));
        }
        heavy.add(new LinkQueues.Line("minecraft:iron_ingot", 512));
        try {
            StockWireCodec.encodeResult(new StockWireCodec.Result(UUID.randomUUID(), network, 0, 1, heavy));
            throw new AssertionError("an oversized keyed stock page was silently stripped of its keys");
        } catch (IOException expected) { }
        var heavyPages = StockWireCodec.paginate(heavy, network);
        var reassembled = new java.util.ArrayList<LinkQueues.Line>();
        for (int page = 0; page < heavyPages.size(); page++) {
            var pageRows = heavyPages.get(page);
            var pageData = new StockWireCodec.Result(UUID.randomUUID(), network, page, heavyPages.size(), pageRows);
            byte[] pageBytes = StockWireCodec.encodeResult(pageData);
            require(pageBytes.length <= StockWireCodec.MAX_BYTES && pageRows.size() <= StockWireCodec.PAGE_ITEMS,
                    "a paginated stock page exceeded its byte or row budget");
            reassembled.addAll(StockWireCodec.decodeResult(pageBytes).items());
        }
        require(reassembled.equals(heavy), "byte-based stock pagination lost or reordered keyed rows");

        // Pad a page to exactly MAX_BYTES, then add one plain row and require a split.
        int plainOverhead = 4 + "minecraft:stone".length() + 4 + 1;
        int keyedOverhead = plainOverhead + 4;
        var boundaryRows = new java.util.ArrayList<LinkQueues.Line>();
        boundaryRows.add(new LinkQueues.Line("minecraft:stone", 1, longKey));
        while (StockWireCodec.encodeResult(new StockWireCodec.Result(
                UUID.randomUUID(), network, 0, 1, boundaryRows)).length
                + keyedOverhead + longKey.length() <= StockWireCodec.MAX_BYTES) {
            boundaryRows.add(new LinkQueues.Line("minecraft:stone", boundaryRows.size() + 1, longKey));
        }
        var probe = new StockWireCodec.Result(UUID.randomUUID(), network, 0, 1, boundaryRows);
        int slack = StockWireCodec.MAX_BYTES - StockWireCodec.encodeResult(probe).length;
        if (slack > keyedOverhead) {
            boundaryRows.add(new LinkQueues.Line("minecraft:stone", 999, "k".repeat(slack - keyedOverhead)));
        } else {
            LinkQueues.Line last = boundaryRows.remove(boundaryRows.size() - 1);
            boundaryRows.add(new LinkQueues.Line(last.itemId(), last.count(),
                    last.keyNbt().substring(0, last.keyNbt().length() - slack - plainOverhead)));
            boundaryRows.add(new LinkQueues.Line("minecraft:stone", 999, ""));
        }
        StockWireCodec.Result exactPage = new StockWireCodec.Result(UUID.randomUUID(), network, 0, 1, boundaryRows);
        require(StockWireCodec.encodeResult(exactPage).length == StockWireCodec.MAX_BYTES
                        && StockWireCodec.paginate(boundaryRows, network).size() == 1,
                "a stock page that exactly fills MAX_BYTES was split");
        var overflowRows = new java.util.ArrayList<>(boundaryRows);
        overflowRows.add(new LinkQueues.Line("minecraft:iron_ingot", 1));
        require(StockWireCodec.paginate(overflowRows, network).size() == 2,
                "a stock page one row over MAX_BYTES was not split");
        require(StockWireCodec.paginate(List.of(), network).isEmpty(),
                "an empty stock snapshot should produce no pre-cut pages");
        try {
            StockWireCodec.decodeResult(java.util.Arrays.copyOf(keyedStockBytes, keyedStockBytes.length + 1));
            throw new AssertionError("keyed stock result trailing data was accepted");
        } catch (IOException expected) {
        }
        // A warehouse with 5,000 item types must not create one 5,000-line transport message.
        // Every page has an explicit index and a strict small byte/count budget.
        var largeStock = new java.util.ArrayList<LinkQueues.Line>();
        for (int i = 0; i < 5_000; i++) {
            largeStock.add(new LinkQueues.Line("minecraft:stone", i + 1));
        }
        int pages = (largeStock.size() + StockWireCodec.PAGE_ITEMS - 1) / StockWireCodec.PAGE_ITEMS;
        require(pages > 1 && pages < StockWireCodec.MAX_PAGES, "invalid test page count");
        int transferred = 0;
        for (int page = 0; page < pages; page++) {
            var requestPage = new StockWireCodec.Query(UUID.randomUUID(), network, page);
            require(StockWireCodec.decodeQuery(StockWireCodec.encodeQuery(requestPage)).equals(requestPage),
                    "paged stock query lost the page cursor");
            int begin = page * StockWireCodec.PAGE_ITEMS;
            var pageData = new StockWireCodec.Result(requestPage.queryId(), network, page, pages,
                    largeStock.subList(begin, Math.min(largeStock.size(), begin + StockWireCodec.PAGE_ITEMS)));
            byte[] pageBytes = StockWireCodec.encodeResult(pageData);
            require(pageBytes.length <= StockWireCodec.MAX_BYTES &&
                            StockWireCodec.decodeResult(pageBytes).equals(pageData),
                    "bounded stock page failed a round trip");
            transferred += pageData.items().size();
        }
        require(transferred == largeStock.size(), "large warehouse stock pages lost item rows");
        try {
            new StockWireCodec.Result(UUID.randomUUID(), network, 0, 1, largeStock);
            throw new AssertionError("an unbounded stock response was allowed");
        } catch (IllegalArgumentException expected) { }
        try {
            StockWireCodec.decodeResult(Arrays.copyOf(stockBytes, stockBytes.length + 1));
            throw new AssertionError("stock result trailing data was accepted");
        } catch (IOException expected) {
        }

        PackageStripCodec.Notice notice = new PackageStripCodec.Notice(parcelId,
                List.of("item:example:missing_ore", "component:example:missing_component"),
                "missing_registry_entries");
        byte[] noticeBytes = PackageStripCodec.encode(notice);
        require(PackageStripCodec.decode(noticeBytes).equals(notice),
                "strip notice changed during round trip");
        try {
            PackageStripCodec.decode(Arrays.copyOf(noticeBytes, noticeBytes.length + 1));
            throw new AssertionError("strip notice trailing data was accepted");
        } catch (IOException expected) {
        }
        try {
            PackageStripCodec.decode(new byte[0]);
            throw new AssertionError("an empty strip notice was accepted");
        } catch (IOException expected) {
        }

        require(ParcelEscrowPump.shouldResend(0, true, ParcelEscrowPump.STRIP_LIMIT),
                "the first strip must be sent again");
        require(!ParcelEscrowPump.shouldResend(0, false, ParcelEscrowPump.STRIP_LIMIT),
                "a parcel nothing was removed from must not be sent again");
        require(!ParcelEscrowPump.shouldResend(ParcelEscrowPump.STRIP_LIMIT, true, ParcelEscrowPump.STRIP_LIMIT),
                "the strip limit must stop resending");

        // Route resolution: the parcel's own route wins, then its Create order, then the dock default.
        RemoteRoute parcelRoute = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        RemoteRoute orderRoute = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        RemoteRoute dockDefault = RemoteRoute.create(UUID.randomUUID(), UUID.randomUUID());
        require(RouteResolution.resolve(Optional.of(parcelRoute), Optional.of(orderRoute), Optional.of(dockDefault))
                .orElseThrow().equals(parcelRoute), "the parcel route must win over the order route");
        require(RouteResolution.resolve(Optional.empty(), Optional.of(orderRoute), Optional.of(dockDefault))
                .orElseThrow().equals(orderRoute), "the order route must win over the dock default");
        require(RouteResolution.resolve(Optional.empty(), Optional.empty(), Optional.of(dockDefault))
                .orElseThrow().equals(dockDefault), "a plain parcel must use the dock default");
        require(RouteResolution.resolve(Optional.empty(), Optional.empty(), Optional.empty()).isEmpty(),
                "a parcel with no route at all must not be sent anywhere");

        // Dock selection: the highest priority tier that has room takes turns; a full group is reported.
        List<DockSelection.Candidate> candidates = List.of(
                new DockSelection.Candidate(0, true),
                new DockSelection.Candidate(5, false),
                new DockSelection.Candidate(5, true),
                new DockSelection.Candidate(1, true));
        require(DockSelection.select(candidates, 0) == 2, "the free dock of the highest priority must win");
        require(DockSelection.select(candidates, 3) == 2, "a busy higher tier must not be selected");
        require(DockSelection.select(List.of(
                new DockSelection.Candidate(3, true),
                new DockSelection.Candidate(3, true)), 1) == 1, "equal priorities must take turns");
        require(DockSelection.select(List.of(new DockSelection.Candidate(0, false)), 0) == 0,
                "a full group must report its first dock so the stall can be explained");
        require(DockSelection.select(List.of(), 0) == -1, "an empty group must report no dock");
    }

    /**
     * 老版本发来的订单还要能读。
     *
     * <p>配对的两台服务器是一台一台重启的，所以「一台已经会写第二个地址、另一台还不会」是
     * 升级当天的常态，不是异常。版本 1 的载荷里没有那段字符串，按版本号跳过它 —— 跳过而不是
     * 读一个空串，因为读空串会把后面的行数当成地址吃掉，整张订单从此错位。
     */
    private static void acceptsVersionOneOrder() throws Exception {
        RemoteNetworkId network = new RemoteNetworkId(1, UUID.randomUUID(), UUID.randomUUID(),
                "minecraft:overworld", UUID.randomUUID());
        UUID group = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeInt(0x44534f52);
        out.writeInt(1);
        for (UUID id : List.of(network.nodeId(), network.worldId())) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, network.dimensionId());
        out.writeLong(network.createFrequency().getMostSignificantBits());
        out.writeLong(network.createFrequency().getLeastSignificantBits());
        for (UUID id : List.of(group, correlation, child)) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, "旧版地址");
        out.writeInt(1);
        writeString(out, "minecraft:iron_ingot");
        out.writeInt(16);
        OrderRequestCodec.Request decoded = OrderRequestCodec.decode(bytes.toByteArray());
        require(decoded.address().equals("旧版地址"), "a version 1 order lost its address");
        require(decoded.homeAddress().isEmpty(), "a version 1 order invented a home address");
        require(decoded.destinationNodeId() == null,
                "a version 1 order invented a receiving-address node");
        require(decoded.distantNetworkId() == null,
                "a version 1 order invented a Distant Stock network");
        require(decoded.lines().size() == 1 && decoded.lines().getFirst().count() == 16,
                "a version 1 order lost its lines behind the missing field");
    }

    /** Version 2 has the post-crossing address, but predates the explicit receiving-address node. */
    private static void acceptsVersionTwoOrder() throws Exception {
        RemoteNetworkId network = new RemoteNetworkId(1, UUID.randomUUID(), UUID.randomUUID(),
                "minecraft:overworld", UUID.randomUUID());
        UUID group = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeInt(0x44534f52);
        out.writeInt(2);
        for (UUID id : List.of(network.nodeId(), network.worldId())) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, network.dimensionId());
        out.writeLong(network.createFrequency().getMostSignificantBits());
        out.writeLong(network.createFrequency().getLeastSignificantBits());
        for (UUID id : List.of(group, correlation, child)) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, "乙站发货口");
        writeString(out, "甲站收货口");
        out.writeInt(1);
        writeString(out, "minecraft:gold_ingot");
        out.writeInt(7);
        OrderRequestCodec.Request decoded = OrderRequestCodec.decode(bytes.toByteArray());
        require(decoded.address().equals("乙站发货口"), "a version 2 order lost its source-side address");
        require(decoded.homeAddress().equals("甲站收货口"),
                "a version 2 order lost its post-crossing address");
        require(decoded.destinationNodeId() == null,
                "a version 2 order invented a receiving-address node");
        require(decoded.distantNetworkId() == null,
                "a version 2 order invented a Distant Stock network");
        require(decoded.lines().size() == 1 && decoded.lines().getFirst().count() == 7,
                "a version 2 order lost its lines behind the missing destination-node field");
    }

    /** Version 3 knew the destination node, but not the Distant Stock network scope. */
    private static void acceptsVersionThreeOrder() throws Exception {
        RemoteNetworkId network = new RemoteNetworkId(1, UUID.randomUUID(), UUID.randomUUID(),
                "minecraft:overworld", UUID.randomUUID());
        UUID group = UUID.randomUUID();
        UUID destinationNode = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeInt(0x44534f52);
        out.writeInt(3);
        for (UUID id : List.of(network.nodeId(), network.worldId())) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, network.dimensionId());
        out.writeLong(network.createFrequency().getMostSignificantBits());
        out.writeLong(network.createFrequency().getLeastSignificantBits());
        out.writeLong(group.getMostSignificantBits());
        out.writeLong(group.getLeastSignificantBits());
        out.writeBoolean(true);
        out.writeLong(destinationNode.getMostSignificantBits());
        out.writeLong(destinationNode.getLeastSignificantBits());
        for (UUID id : List.of(correlation, child)) {
            out.writeLong(id.getMostSignificantBits());
            out.writeLong(id.getLeastSignificantBits());
        }
        writeString(out, "乙服打包口");
        writeString(out, "丙服落地口");
        out.writeInt(1);
        writeString(out, "minecraft:copper_ingot");
        out.writeInt(9);

        OrderRequestCodec.Request decoded = OrderRequestCodec.decode(bytes.toByteArray());
        require(destinationNode.equals(decoded.destinationNodeId()),
                "a version 3 order lost its destination node");
        require(decoded.distantNetworkId() == null,
                "a version 3 order invented a Distant Stock network");
        require(decoded.homeAddress().equals("丙服落地口"),
                "a version 3 order lost its post-crossing address");
        require(decoded.lines().size() == 1 && decoded.lines().getFirst().count() == 9,
                "a version 3 order lost its lines behind the missing Distant-network field");
    }

    /**
     * A version 2 announcement, written out by hand.
     *
     * <p>Built here rather than by asking the codec for an old version, because the point of the
     * check is that the reader still understands a payload this build can no longer produce — a
     * peer that has not been updated keeps sending them, and the day it stops being able to read
     * one is the day a linked pair of servers has to be upgraded in lockstep.
     */
    private static byte[] announcementVersionTwo(List<NetworkDirectory.Entry> entries, double tps,
                                                 double mspt) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeInt(0x44534e41);
        out.writeInt(2);
        out.writeInt(entries.size());
        for (NetworkDirectory.Entry entry : entries) {
            RemoteNetworkId id = entry.networkId();
            out.writeLong(id.nodeId().getMostSignificantBits());
            out.writeLong(id.nodeId().getLeastSignificantBits());
            out.writeLong(id.worldId().getMostSignificantBits());
            out.writeLong(id.worldId().getLeastSignificantBits());
            writeString(out, id.dimensionId());
            out.writeLong(id.createFrequency().getMostSignificantBits());
            out.writeLong(id.createFrequency().getLeastSignificantBits());
            writeString(out, entry.server());
            out.writeInt(entry.links());
        }
        out.writeDouble(tps);
        out.writeDouble(mspt);
        return bytes.toByteArray();
    }

    private static byte[] announcementVersionThree(List<NetworkDirectory.Entry> entries, UUID owner,
                                                   UUID member, UUID group) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeInt(0x44534e41);
        out.writeInt(3);
        out.writeInt(entries.size());
        for (NetworkDirectory.Entry entry : entries) {
            RemoteNetworkId id = entry.networkId();
            out.writeLong(id.nodeId().getMostSignificantBits());
            out.writeLong(id.nodeId().getLeastSignificantBits());
            out.writeLong(id.worldId().getMostSignificantBits());
            out.writeLong(id.worldId().getLeastSignificantBits());
            writeString(out, id.dimensionId());
            out.writeLong(id.createFrequency().getMostSignificantBits());
            out.writeLong(id.createFrequency().getLeastSignificantBits());
            writeString(out, entry.server());
            out.writeInt(entry.links());
            out.writeBoolean(entry.packable());
        }
        out.writeDouble(20.0);
        out.writeDouble(2.5);
        out.writeInt(1);
        out.writeLong(group.getMostSignificantBits());
        out.writeLong(group.getLeastSignificantBits());
        writeString(out, "旧版接收地址");
        out.writeBoolean(true);
        out.writeLong(owner.getMostSignificantBits());
        out.writeLong(owner.getLeastSignificantBits());
        out.writeBoolean(true);
        out.writeInt(2);
        out.writeInt(1);
        out.writeLong(member.getMostSignificantBits());
        out.writeLong(member.getLeastSignificantBits());
        writeString(out, "Tomori");
        return bytes.toByteArray();
    }

    private static void writeString(java.io.DataOutputStream out, String value) throws Exception {
        byte[] raw = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        out.writeInt(raw.length);
        out.write(raw);
    }

    private static void rejectsOrder(byte[] payload, String message) throws Exception {
        try {
            OrderRequestCodec.decode(payload);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void rejects(byte[] payload, String message) throws Exception {
        try {
            PackageDispatchCodec.decode(payload);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private PackageDispatchCodecCheck() {
    }
}
