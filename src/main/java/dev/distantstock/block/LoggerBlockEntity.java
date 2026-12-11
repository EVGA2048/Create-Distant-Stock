package dev.distantstock.block;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import dev.distantstock.event.EventRegistry;
import dev.distantstock.ModSounds;
import dev.distantstock.routing.RemoteNetworkId;
import dev.distantstock.stock.CreateStock;
import dev.distantstock.stock.NetworkHealth;
import net.minecraft.sounds.SoundSource;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Wall-mounted event/alarm panel. The event history itself remains in {@link EventRegistry}. */
public final class LoggerBlockEntity extends BlockEntity implements IHaveGoggleInformation {
    public static final int SNAPSHOT_LIMIT = 48;
    public static final int PAPER_CAPACITY = 16;

    private UUID createFrequency;
    private RemoteNetworkId networkId;
    private UUID distantNetworkId;
    private EventRegistry.Severity minimumSeverity = EventRegistry.Severity.INFO;
    private AlarmSoundMode alarmSoundMode = AlarmSoundMode.DING_DONG;
    /** When an unacknowledged alarm first began feeding a visible half-ticket. */
    private long alarmReceiptStartedTick = Long.MIN_VALUE;
    /** Start/end of the short full-ticket motion after the operator prints/acknowledges an alarm. */
    private long printedStartedTick = Long.MIN_VALUE;
    private long printedUntilTick;
    private long nextBuzzerTick;
    private int promiseBusySeconds;
    /** Do not alarm on Create's briefly missing network registry while chunks are loading. */
    private int missingNetworkSeconds;
    private boolean networkKnown = true;
    private String displayCode = "PE";
    private int paperRemaining;
    /** Most recent completed lock-operation notice announced by this console. */
    private long lastLockNoticeAt = System.currentTimeMillis();

    public LoggerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LOGGER.get(), pos, state);
    }

    public UUID createFrequency() {
        return createFrequency;
    }

    public UUID distantNetworkId() {
        return distantNetworkId;
    }

    public AlarmSoundMode alarmSoundMode() {
        return alarmSoundMode;
    }

    public void setAlarmSoundMode(AlarmSoundMode mode) {
        alarmSoundMode = mode == null ? AlarmSoundMode.DING_DONG : mode;
        nextBuzzerTick = level == null ? 0 : level.getGameTime();
        sync();
    }

    public String displayCode() {
        return displayCode == null || displayCode.isBlank() ? "--" : displayCode;
    }

    public int paperRemaining() {
        return Math.clamp(paperRemaining, 0, PAPER_CAPACITY);
    }

    public boolean hasPaper() {
        return paperRemaining() > 0;
    }

    /** Installs one replacement roll only after the current roll has run out. */
    public boolean installPaperRoll() {
        if (paperRemaining() > 0) return false;
        paperRemaining = PAPER_CAPACITY;
        sync();
        updateStatus();
        return true;
    }

    public boolean consumePaper() {
        if (!hasPaper()) return false;
        paperRemaining--;
        sync();
        updateStatus();
        return true;
    }

    public void setBinding(RemoteNetworkId network, UUID distantNetworkId) {
        this.networkId = network;
        this.createFrequency = network == null ? null : network.createFrequency();
        this.distantNetworkId = distantNetworkId;
        this.networkKnown = true;
        this.promiseBusySeconds = 0;
        this.missingNetworkSeconds = 0;
        sync();
        updateStatus();
    }

    public void setCreateFrequency(UUID createFrequency) {
        this.createFrequency = createFrequency;
        this.networkId = null;
        this.distantNetworkId = null;
        this.networkKnown = true;
        this.promiseBusySeconds = 0;
        sync();
        updateStatus();
    }

    /** Removes the scope entirely: this logger becomes an all-events console. */
    public void clearBinding() {
        createFrequency = null;
        networkId = null;
        distantNetworkId = null;
        networkKnown = true;
        promiseBusySeconds = 0;
        missingNetworkSeconds = 0;
        sync();
        updateStatus();
    }

    public EventRegistry.Severity minimumSeverity() {
        return minimumSeverity;
    }

    public void setMinimumSeverity(EventRegistry.Severity severity) {
        this.minimumSeverity = severity == null ? EventRegistry.Severity.INFO : severity;
        sync();
        updateStatus();
    }

    /**
     * Snapshot for the panel: active alarms first, then recent history, without duplicates.
     *
     * <p>An alarm that has been active for hours is still more important than the 48 newest cleared
     * INFO rows. The screen limit therefore applies after active rows have been reserved.
     */
    public List<EventRegistry.Record> rows() {
        if (level == null || level.getServer() == null) return List.of();
        EventRegistry events = EventRegistry.get(level.getServer());
        LinkedHashMap<UUID, EventRegistry.Record> rows = new LinkedHashMap<>();
        for (EventRegistry.Record record : events.active()) {
            if (visible(record)) rows.put(record.id(), record);
            if (rows.size() >= SNAPSHOT_LIMIT) return List.copyOf(rows.values());
        }
        for (EventRegistry.Record record : events.recent(EventRegistry.MAX_HISTORY_RECORDS + 256)) {
            if (visible(record)) rows.putIfAbsent(record.id(), record);
            if (rows.size() >= SNAPSHOT_LIMIT) break;
        }
        return List.copyOf(rows.values());
    }

    /** Active rows in this panel's scope, highest severity first. */
    public List<EventRegistry.Record> activeRows() {
        if (level == null || level.getServer() == null) return List.of();
        return EventRegistry.get(level.getServer()).active().stream()
                .filter(this::inScope)
                .filter(record -> record.severity().ordinal() >= minimumSeverity.ordinal())
                .toList();
    }

    private boolean inScope(EventRegistry.Record record) {
        if (createFrequency == null) return true;
        if (createFrequency.equals(record.createFrequency())) return true;
        if (distantNetworkId != null && distantNetworkId.equals(record.distantNetworkId())) return true;
        // The transport is genuinely global. Towers are different: one tower can carry several
        // warehouses, so its event has no honest single frequency. A bound logger only accepts a
        // tower alarm when that tower's geometric reach contains at least one loaded device from
        // this Create network. Device bindings survive the tower stopping, so this remains true at
        // the exact moment its activation snapshot goes dark.
        if (record.createFrequency() == null && "link".equals(record.sourceType())) return true;
        if (record.createFrequency() == null && "chain".equals(record.sourceType()) && level != null) {
            return dev.distantstock.diagnostics.ChainDiagnostics.addressUsedByNetwork(
                    level, record.detail(), createFrequency);
        }
        return record.createFrequency() == null && "tower".equals(record.sourceType())
                && towerAffectsBoundNetwork(record.sourceId());
    }

    private boolean towerAffectsBoundNetwork(String sourceId) {
        if (level == null || level.isClientSide || sourceId == null || createFrequency == null) return false;
        TowerCoreBlockEntity target = null;
        for (TowerCoreBlockEntity tower : LoadedTowers.all()) {
            if (tower.getLevel() != level || tower.tier() == null) continue;
            if (EventRegistry.blockSource(level, tower.getBlockPos()).equals(sourceId)) {
                target = tower;
                break;
            }
        }
        if (target == null) return false;

        BlockPos base = target.getBlockPos();
        long radius = target.tier().radius();
        long radiusSq = radius * radius;

        for (DockBlockEntity dock : LoadedDocks.allDocks()) {
            if (createFrequency.equals(dock.freq()) && underTower(dock.getLevel(), dock.getBlockPos(), base, radiusSq)) {
                return true;
            }
        }
        for (GaugeBlockEntity gauge : LoadedDocks.allGauges()) {
            if (createFrequency.equals(gauge.freq()) && underTower(gauge.getLevel(), gauge.getBlockPos(), base, radiusSq)) {
                return true;
            }
        }
        for (MonitorBlockEntity monitor : LoadedDevices.monitors()) {
            if (createFrequency.equals(monitor.frequency())
                    && underTower(monitor.getLevel(), monitor.getBlockPos(), base, radiusSq)) {
                return true;
            }
        }

        // Packagers do not store the logistics frequency themselves; Create stores it on their
        // stock links. Ask Create's own frequency index and follow each matching link to its packager.
        for (com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour linked
                : com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour
                .getAllPresent(createFrequency, false)) {
            if (!(linked.blockEntity instanceof com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity link)) {
                continue;
            }
            if (link.getPackager() instanceof com.simibubi.create.content.logistics.packager.PackagerBlockEntity packager
                    && RemotePackagerBlockEntity.isRemote(packager)
                    && underTower(packager.getLevel(), packager.getBlockPos(), base, radiusSq)) {
                return true;
            }
        }
        return false;
    }

    private boolean underTower(Level deviceLevel, BlockPos device, BlockPos base, long radiusSq) {
        if (deviceLevel != level) return false;
        long dx = (long) base.getX() - device.getX();
        long dy = (long) base.getY() - device.getY();
        long dz = (long) base.getZ() - device.getZ();
        return dx * dx + dy * dy + dz * dz <= radiusSq;
    }

    public boolean visible(EventRegistry.Record record) {
        return record != null && inScope(record)
                && record.severity().ordinal() >= minimumSeverity.ordinal();
    }

    public LoggerBlock.Status status() {
        return status(scopedActive());
    }

    /**
     * @param scoped this panel's active rows, already computed by the caller
     */
    private LoggerBlock.Status status(List<EventRegistry.Record> scoped) {
        if (!networkKnown) return LoggerBlock.Status.OFFLINE;
        EventRegistry.Severity worst = null;
        boolean unacknowledged = false;
        for (EventRegistry.Record record : scoped) {
            if (record.severity() == EventRegistry.Severity.INFO) continue;
            if (worst == null || record.severity().ordinal() > worst.ordinal()) {
                worst = record.severity();
                unacknowledged = !record.acknowledged();
            } else if (record.severity() == worst && !record.acknowledged()) {
                unacknowledged = true;
            }
        }
        if (worst == EventRegistry.Severity.ERROR) {
            return unacknowledged ? LoggerBlock.Status.ERROR : LoggerBlock.Status.ERROR_ACK;
        }
        if (worst == EventRegistry.Severity.WARN) {
            return unacknowledged ? LoggerBlock.Status.WARN : LoggerBlock.Status.WARN_ACK;
        }
        // Paper empty is a maintenance condition, not a process alarm. It only changes the
        // two-character maintenance code (OK -> PE); it must not turn the panel yellow, start the
        // buzzer or enter the ACK/printing state machine on its own.
        return LoggerBlock.Status.NORMAL;
    }

    /**
     * This panel's active rows: in scope, above the severity filter, most urgent first.
     *
     * <p>Not cheap. {@code EventRegistry.active()} sorts the whole ledger every time it is asked,
     * and {@link #inScope} answers tower and chain records by sweeping every loaded tower, dock,
     * gauge, monitor and stock link. Readers on the tick path therefore take one list from
     * {@link #serverTick} and share it instead of each asking again; the convenience overloads
     * below are for the callers that run once an operator action or once a second.
     */
    private List<EventRegistry.Record> scopedActive() {
        if (level == null || level.getServer() == null) return List.of();
        return EventRegistry.get(level.getServer()).active().stream()
                .filter(this::inScope)
                .filter(record -> record.severity().ordinal() >= minimumSeverity.ordinal())
                .toList();
    }

    /** Highest-priority active warning/error that has not been printed/acknowledged yet. */
    public EventRegistry.Record nextPrintableAlarm() {
        return nextPrintableAlarm(scopedActive());
    }

    private EventRegistry.Record nextPrintableAlarm(List<EventRegistry.Record> scoped) {
        for (EventRegistry.Record record : scoped) {
            if (record.severity() != EventRegistry.Severity.INFO && !record.printed()) return record;
        }
        return null;
    }

    /** Highest-priority active alarm that still needs the operator's silence/ACK gesture. */
    public EventRegistry.Record nextUnacknowledgedAlarm() {
        return nextUnacknowledgedAlarm(scopedActive());
    }

    private EventRegistry.Record nextUnacknowledgedAlarm(List<EventRegistry.Record> scoped) {
        for (EventRegistry.Record record : scoped) {
            if (record.severity() != EventRegistry.Severity.INFO && !record.acknowledged()) return record;
        }
        return null;
    }

    /** Re-evaluates lamps/nixies immediately after an operator ACK or print changes the event ledger. */
    public void operatorEventChanged() {
        if (level == null || level.isClientSide) return;
        sync();
        updateStatus();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LoggerBlockEntity be) {
        if (level.isClientSide) return;
        if (state.hasProperty(LoggerBlock.PRINTED) && state.getValue(LoggerBlock.PRINTED)
                && level.getGameTime() >= be.printedUntilTick) {
            be.setPrinted(false);
        }
        List<EventRegistry.Record> scoped;
        if (level.getGameTime() % 20 == 0) {
            be.sampleNetworkHealth();
            be.tickOperationNotices();
            // sampleNetworkHealth raises and clears this panel's own conditions, so the rows have
            // to be read back after it rather than before.
            scoped = be.scopedActive();
            be.updateStatus(scoped);
        } else {
            scoped = be.scopedActive();
        }
        be.tickBuzzer(scoped);
    }

    /** Shows the physical paper output briefly after a successful print/ack operation. */
    public void showPrintedReceipt() {
        if (level == null || level.isClientSide) return;
        // The half-ticket represented "this incident still needs a print". A full print replaces
        // it; if another event is pending, the next server tick starts a fresh half-ticket for it.
        alarmReceiptStartedTick = Long.MIN_VALUE;
        printedStartedTick = level.getGameTime();
        printedUntilTick = printedStartedTick + 60;
        setPrinted(true);
        sync();
        updateStatus();
    }

    /**
     * Visual paper travel for the client renderer, 0 = hidden, .5 = alarm waiting, 1 = fully printed.
     * The paper is purely visual until the operator confirms a print; the half-ticket never consumes
     * the roll or creates an item by itself.
     */
    public float receiptExtension(float partialTick) {
        if (level == null) return 0f;
        double now = level.getGameTime() + partialTick;
        BlockState state = getBlockState();

        if (state.hasProperty(LoggerBlock.PRINTED) && state.getValue(LoggerBlock.PRINTED)
                && printedStartedTick != Long.MIN_VALUE) {
            double feed = Math.clamp((now - printedStartedTick) / 6.0, 0.0, 1.0);
            double extension = .5 + .5 * smooth(feed);
            double remaining = printedUntilTick - now;
            if (remaining < 8.0) {
                extension *= Math.clamp(remaining / 8.0, 0.0, 1.0);
            }
            return (float) extension;
        }

        LoggerBlock.Status status = state.hasProperty(LoggerBlock.STATUS)
                ? state.getValue(LoggerBlock.STATUS) : LoggerBlock.Status.NORMAL;
        boolean activeAlarm = status == LoggerBlock.Status.WARN || status == LoggerBlock.Status.ERROR
                || status == LoggerBlock.Status.WARN_ACK || status == LoggerBlock.Status.ERROR_ACK;
        if (!activeAlarm || !hasPaper() || alarmReceiptStartedTick == Long.MIN_VALUE) return 0f;
        double feed = Math.clamp((now - alarmReceiptStartedTick) / 10.0, 0.0, 1.0);
        return (float) (.5 * smooth(feed));
    }

    private static double smooth(double value) {
        return value * value * (3.0 - 2.0 * value);
    }

    private void setPrinted(boolean printed) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(LoggerBlock.PRINTED) || state.getValue(LoggerBlock.PRINTED) == printed) return;
        level.setBlock(worldPosition, state.setValue(LoggerBlock.PRINTED, printed), 3);
        setChanged();
    }

    private void updateStatus() {
        updateStatus(scopedActive());
    }

    private void updateStatus(List<EventRegistry.Record> scoped) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(LoggerBlock.STATUS)) return;
        LoggerBlock.Status next = status(scoped);
        String nextCode = codeFor(next, scoped);
        boolean codeChanged = !nextCode.equals(displayCode);
        displayCode = nextCode;
        if (state.getValue(LoggerBlock.STATUS) != next) level.setBlock(worldPosition, state.setValue(LoggerBlock.STATUS, next), 3);
        if (codeChanged) sync();
    }

    private String codeFor(LoggerBlock.Status status, List<EventRegistry.Record> scoped) {
        if (status == LoggerBlock.Status.OFFLINE) return "--";
        if (status == LoggerBlock.Status.NORMAL) return hasPaper() ? "OK" : "PE";
        if (status == LoggerBlock.Status.ERROR) return "ER";
        if (status == LoggerBlock.Status.ERROR_ACK) {
            return hasAcknowledgedUnprinted(EventRegistry.Severity.ERROR, scoped) ? "AC" : "ER";
        }
        if (status == LoggerBlock.Status.WARN_ACK) {
            return hasAcknowledgedUnprinted(EventRegistry.Severity.WARN, scoped) ? "AC" : "AL";
        }
        return "AL";
    }

    /** AC is the operator-action latch: ACK/silenced, but the mandatory incident slip is not out. */
    private boolean hasAcknowledgedUnprinted(EventRegistry.Severity severity,
                                             List<EventRegistry.Record> scoped) {
        for (EventRegistry.Record record : scoped) {
            if (record.severity() == severity && record.acknowledged() && !record.printed()) {
                return true;
            }
        }
        return false;
    }

    private void tickBuzzer(List<EventRegistry.Record> scoped) {
        if (level == null || level.isClientSide) return;
        EventRegistry.Record printable = nextPrintableAlarm(scoped);
        if (printable == null) {
            if (alarmReceiptStartedTick != Long.MIN_VALUE) {
                alarmReceiptStartedTick = Long.MIN_VALUE;
                sync();
            }
        } else if (hasPaper() && alarmReceiptStartedTick == Long.MIN_VALUE) {
            alarmReceiptStartedTick = level.getGameTime();
            sync();
        }

        // Paper/printing and sound acknowledgement are deliberately independent. An out-of-paper
        // logger may be silenced; AC stays latched because nextPrintableAlarm still finds the event.
        EventRegistry.Record alarm = nextUnacknowledgedAlarm(scoped);
        if (alarm == null) {
            nextBuzzerTick = level.getGameTime();
            return;
        }
        long now = level.getGameTime();
        if (now < nextBuzzerTick) return;
        switch (alarmSoundMode) {
            case DING_DONG -> {
                level.playSound(null, worldPosition, ModSounds.WALL_SOUNDER_B2.get(),
                        SoundSource.BLOCKS,
                        alarm.severity() == EventRegistry.Severity.ERROR ? 0.82f : 0.68f, 1.0f);
                nextBuzzerTick = now + 30;
            }
            case SWEEP -> {
                level.playSound(null, worldPosition, ModSounds.WALL_SOUNDER_F1.get(),
                        SoundSource.BLOCKS,
                        alarm.severity() == EventRegistry.Severity.ERROR ? 0.82f : 0.68f, 1.0f);
                nextBuzzerTick = now + 90;
            }
            case BUZZER -> {
                level.playSound(null, worldPosition, ModSounds.STACK_LIGHT_BUZZER.get(),
                        SoundSource.BLOCKS,
                        alarm.severity() == EventRegistry.Severity.ERROR ? 0.78f : 0.58f,
                        alarm.severity() == EventRegistry.Severity.ERROR ? 1.0f : 1.08f);
                nextBuzzerTick = now + (alarm.severity() == EventRegistry.Severity.ERROR ? 22 : 60);
            }
        }
    }

    /** One quiet control-room chime for each newly completed network-lock operation in scope. */
    private void tickOperationNotices() {
        if (level == null || level.isClientSide || level.getServer() == null) return;
        long newest = lastLockNoticeAt;
        for (EventRegistry.Record record : EventRegistry.get(level.getServer()).recent(32)) {
            if (!EventRegistry.Codes.NETWORK_LOCKED.equals(record.code())
                    || record.severity() != EventRegistry.Severity.INFO
                    || record.createdAt() <= lastLockNoticeAt
                    || !inScope(record)) {
                continue;
            }
            newest = Math.max(newest, record.createdAt());
        }
        if (newest == lastLockNoticeAt) return;
        lastLockNoticeAt = newest;
        level.playSound(null, worldPosition, ModSounds.WALL_SOUNDER_B2.get(),
                SoundSource.BLOCKS, 0.52f, 1.12f);
        setChanged();
    }

    private void sampleNetworkHealth() {
        if (level == null || level.isClientSide || level.getServer() == null
                || createFrequency == null || networkId == null) return;
        // An imported remote network has a Create frequency, but its Create logistics registry
        // lives on the other server. Looking up that frequency locally reports a spurious outage.
        java.util.UUID localNode = dev.distantstock.link.TranserverBridge.localNodeUuid();
        if (networkId != null && (localNode == null || !networkId.nodeId().equals(localNode))) {
            networkKnown = true;
            missingNetworkSeconds = 0;
            promiseBusySeconds = 0;
            // This frequency belongs to a different server, so any previous local-only lookup
            // failure must not remain latched as this panel's "network disconnected" alarm.
            EventRegistry.get(level.getServer()).clear(EventRegistry.Codes.NETWORK_OFFLINE,
                    "network", "network:" + createFrequency, System.currentTimeMillis());
            return;
        }
        NetworkHealth health = CreateStock.health(createFrequency, 4);
        missingNetworkSeconds = health.known() ? 0 : Math.min(60, missingNetworkSeconds + 1);
        // A missing Create registry entry is only "unknown": all stock-link chunks may simply be
        // unloaded. There is no honest way to distinguish that from a deleted network here, so do
        // not manufacture an ERROR alarm from absence alone. After a short grace period the front
        // panel shows OFFLINE/--, while real loaded-network faults still come from links/promise data.
        networkKnown = health.known() || missingNetworkSeconds < 5;
        EventRegistry events = EventRegistry.get(level.getServer());
        String source = "network:" + createFrequency;
        long now = System.currentTimeMillis();
        // Clear the legacy false-positive alarm produced by older builds.
        events.clear(EventRegistry.Codes.NETWORK_OFFLINE, "network", source, now);
        condition(events, EventRegistry.Codes.NETWORK_LINKS_OFFLINE, EventRegistry.Severity.WARN,
                health.known() && health.offline() > 0, source,
                health.offline() + " / " + health.totalLinks() + " logistics links offline", now);
        // Old builds modelled a deliberate access-control lock as a persistent WARN. Clear that
        // legacy condition; new lock operations are completed INFO notices raised at the moment
        // the operator actually toggles the network.
        events.clear(EventRegistry.Codes.NETWORK_LOCKED, "network", source, now);

        if (health.known() && !health.idle()) promiseBusySeconds++;
        else promiseBusySeconds = 0;
        EventRegistry.Severity stallSeverity = promiseBusySeconds >= 180
                ? EventRegistry.Severity.ERROR : EventRegistry.Severity.WARN;
        condition(events, EventRegistry.Codes.AUTOMATION_STALLED, stallSeverity,
                promiseBusySeconds >= 60, source,
                "Create package promise pending for " + promiseBusySeconds + "s", now);
    }

    private void condition(EventRegistry events, String code, EventRegistry.Severity severity,
                           boolean active, String source, String detail, long now) {
        if (active) {
            if (events.active(code, "network", source).isEmpty()) {
                events.raise(severity, code, "network", source, detail,
                        createFrequency, distantNetworkId, now);
            } else if (severity == EventRegistry.Severity.ERROR) {
                // Raising an existing WARN once at ERROR upgrades its severity in-place.
                EventRegistry.Record current = events.active(code, "network", source).orElse(null);
                if (current != null && current.severity() != EventRegistry.Severity.ERROR) {
                    events.raise(severity, code, "network", source, detail,
                            createFrequency, distantNetworkId, now);
                }
            }
        } else {
            events.clear(code, "network", source, now);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (createFrequency != null) tag.putUUID("CreateFrequency", createFrequency);
        if (networkId != null) tag.put("RemoteNetwork", networkId.save());
        if (distantNetworkId != null) tag.putUUID("DistantNetwork", distantNetworkId);
        tag.putString("MinimumSeverity", minimumSeverity.name());
        tag.putString("AlarmSoundMode", alarmSoundMode.name());
        if (alarmReceiptStartedTick != Long.MIN_VALUE) tag.putLong("AlarmReceiptStartedTick", alarmReceiptStartedTick);
        if (printedStartedTick != Long.MIN_VALUE) tag.putLong("PrintedStartedTick", printedStartedTick);
        if (printedUntilTick > 0) tag.putLong("PrintedUntilTick", printedUntilTick);
        tag.putInt("PromiseBusySeconds", promiseBusySeconds);
        tag.putBoolean("NetworkKnown", networkKnown);
        tag.putString("DisplayCode", displayCode);
        tag.putLong("LastLockNoticeAt", lastLockNoticeAt);
        tag.putInt("PaperRemaining", paperRemaining());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        createFrequency = tag.hasUUID("CreateFrequency") ? tag.getUUID("CreateFrequency") : null;
        networkId = tag.contains("RemoteNetwork") ? RemoteNetworkId.read(tag.getCompound("RemoteNetwork")).orElse(null) : null;
        distantNetworkId = tag.hasUUID("DistantNetwork") ? tag.getUUID("DistantNetwork") : null;
        try {
            minimumSeverity = tag.contains("MinimumSeverity")
                    ? EventRegistry.Severity.valueOf(tag.getString("MinimumSeverity"))
                    : EventRegistry.Severity.INFO;
        } catch (IllegalArgumentException ignored) {
            minimumSeverity = EventRegistry.Severity.INFO;
        }
        try {
            alarmSoundMode = tag.contains("AlarmSoundMode")
                    ? AlarmSoundMode.valueOf(tag.getString("AlarmSoundMode"))
                    : AlarmSoundMode.DING_DONG;
        } catch (IllegalArgumentException ignored) {
            alarmSoundMode = AlarmSoundMode.DING_DONG;
        }
        alarmReceiptStartedTick = tag.contains("AlarmReceiptStartedTick")
                ? tag.getLong("AlarmReceiptStartedTick") : Long.MIN_VALUE;
        printedStartedTick = tag.contains("PrintedStartedTick")
                ? tag.getLong("PrintedStartedTick") : Long.MIN_VALUE;
        printedUntilTick = tag.getLong("PrintedUntilTick");
        promiseBusySeconds = tag.getInt("PromiseBusySeconds");
        networkKnown = !tag.contains("NetworkKnown") || tag.getBoolean("NetworkKnown");
        displayCode = tag.contains("DisplayCode") ? tag.getString("DisplayCode") : "OK";
        lastLockNoticeAt = tag.contains("LastLockNoticeAt")
                ? tag.getLong("LastLockNoticeAt") : System.currentTimeMillis();
        paperRemaining = Math.clamp(tag.getInt("PaperRemaining"), 0, PAPER_CAPACITY);
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tip, boolean sneaking) {
        GoggleText.title(tip, "block.distantstock.logger");
        GoggleText.value(tip, "goggle.distantstock.logger.paper",
                hasPaper() ? ChatFormatting.GREEN : ChatFormatting.RED,
                paperRemaining(), PAPER_CAPACITY);
        if (!hasPaper()) {
            GoggleText.value(tip, "goggle.distantstock.logger.no_paper", ChatFormatting.GOLD);
        }
        return true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private void sync() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** Three operator-selectable alarm sounds. There is deliberately no silent mode. */
    public enum AlarmSoundMode {
        DING_DONG,
        SWEEP,
        BUZZER
    }
}
