package dev.distantstock.net;

import dev.distantstock.DistantStock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = DistantStock.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ModNet {
    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent e) {
        // v13: local announcer editor packets were added alongside the 9.4.3 control-plane work.
        // Keep mixed client/server builds from silently accepting payload sets they do not share.
        // v12 introduced LinkSnapshotS2C protocol-compatibility counters.
        // v20: ether boost payload for resonant chestplate flight.
        // v21: boost became a held on/off state instead of a one-shot impulse.
        // v22: order and stock lines carry the item's components next to its id.
        PayloadRegistrar r = e.registrar("22");
        r.playToServer(SetAddressC2S.TYPE, SetAddressC2S.STREAM_CODEC, SetAddressC2S::handle);
        r.playToServer(PlaceOrderC2S.TYPE, PlaceOrderC2S.STREAM_CODEC, PlaceOrderC2S::handle);
        r.playToServer(JoinNetworkC2S.TYPE, JoinNetworkC2S.STREAM_CODEC, JoinNetworkC2S::handle);
        r.playToServer(OpenRequesterC2S.TYPE, OpenRequesterC2S.STREAM_CODEC, OpenRequesterC2S::handle);
        r.playToServer(SaveAdminC2S.TYPE, SaveAdminC2S.STREAM_CODEC, SaveAdminC2S::handle);
        r.playToServer(SetTowerSettingsC2S.TYPE, SetTowerSettingsC2S.STREAM_CODEC, SetTowerSettingsC2S::handle);
        r.playToServer(RequestTowerSnapshotC2S.TYPE, RequestTowerSnapshotC2S.STREAM_CODEC,
                RequestTowerSnapshotC2S::handle);
        r.playToServer(SetDockGroupC2S.TYPE, SetDockGroupC2S.STREAM_CODEC, SetDockGroupC2S::handle);
        r.playToServer(ConfigureDockC2S.TYPE, ConfigureDockC2S.STREAM_CODEC, ConfigureDockC2S::handle);
        r.playToServer(BindGaugePanelC2S.TYPE, BindGaugePanelC2S.STREAM_CODEC, BindGaugePanelC2S::handle);
        r.playToServer(BindPanelFromTerminalC2S.TYPE, BindPanelFromTerminalC2S.STREAM_CODEC,
                BindPanelFromTerminalC2S::handle);
        r.playToServer(ForgetRemoteGroupC2S.TYPE, ForgetRemoteGroupC2S.STREAM_CODEC,
                ForgetRemoteGroupC2S::handle);
        r.playToServer(SetRequesterTargetC2S.TYPE, SetRequesterTargetC2S.STREAM_CODEC,
                SetRequesterTargetC2S::handle);
        r.playToServer(GroupMemberC2S.TYPE, GroupMemberC2S.STREAM_CODEC, GroupMemberC2S::handle);
        r.playToServer(DistantNetworkActionC2S.TYPE, DistantNetworkActionC2S.STREAM_CODEC,
                DistantNetworkActionC2S::handle);
        r.playToServer(DistantDeviceActionC2S.TYPE, DistantDeviceActionC2S.STREAM_CODEC,
                DistantDeviceActionC2S::handle);
        r.playToServer(SetCreateNetworkLockC2S.TYPE, SetCreateNetworkLockC2S.STREAM_CODEC,
                SetCreateNetworkLockC2S::handle);
        r.playToServer(LoggerActionC2S.TYPE, LoggerActionC2S.STREAM_CODEC, LoggerActionC2S::handle);
        r.playToServer(SetCacheFrogportReleaseC2S.TYPE, SetCacheFrogportReleaseC2S.STREAM_CODEC,
                SetCacheFrogportReleaseC2S::handle);
        r.playToServer(SaveAnnouncerC2S.TYPE, SaveAnnouncerC2S.STREAM_CODEC, SaveAnnouncerC2S::handle);
        r.playToServer(EtherBoostC2S.TYPE, EtherBoostC2S.STREAM_CODEC, EtherBoostC2S::handle);
        r.playToClient(RemoteGroupsS2C.TYPE, RemoteGroupsS2C.STREAM_CODEC, RemoteGroupsS2C::handle);
        r.playToClient(OpenMonitorS2C.TYPE, OpenMonitorS2C.STREAM_CODEC, OpenMonitorS2C::handle);
        r.playToClient(LinkSnapshotS2C.TYPE, LinkSnapshotS2C.STREAM_CODEC, LinkSnapshotS2C::handle);
        r.playToClient(StockSyncS2C.TYPE, StockSyncS2C.STREAM_CODEC, StockSyncS2C::handle);
        r.playToClient(AdminConfigS2C.TYPE, AdminConfigS2C.STREAM_CODEC, AdminConfigS2C::handle);
        r.playToClient(DockGroupsS2C.TYPE, DockGroupsS2C.STREAM_CODEC, DockGroupsS2C::handle);
        r.playToClient(DistantNetworkStateS2C.TYPE, DistantNetworkStateS2C.STREAM_CODEC,
                DistantNetworkStateS2C::handle);
        r.playToClient(DistantDeviceStateS2C.TYPE, DistantDeviceStateS2C.STREAM_CODEC,
                DistantDeviceStateS2C::handle);
        r.playToClient(CreateNetworkLockS2C.TYPE, CreateNetworkLockS2C.STREAM_CODEC,
                CreateNetworkLockS2C::handle);
        r.playToClient(OpenLoggerS2C.TYPE, OpenLoggerS2C.STREAM_CODEC, OpenLoggerS2C::handle);
        r.playToClient(OpenAnnouncerS2C.TYPE, OpenAnnouncerS2C.STREAM_CODEC, OpenAnnouncerS2C::handle);
        r.playToClient(CloakStateS2C.TYPE, CloakStateS2C.STREAM_CODEC, CloakStateS2C::handle);
    }

    private ModNet() {
    }
}
