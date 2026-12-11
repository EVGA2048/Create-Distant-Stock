package dev.distantstock;

import dev.distantstock.block.ModBlocks;
import dev.distantstock.block.NixieClockBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("distantstock")
@PrefixGameTestTemplate(false)
public final class NixieClockGameTests {
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void formatsMinecraftTimeInBothModes(GameTestHelper h) {
        h.assertTrue("06:00".equals(NixieClockBlockEntity.formatTime(0, true)), "0 ticks should be 06:00");
        h.assertTrue("12:00".equals(NixieClockBlockEntity.formatTime(6000, true)), "6000 ticks should be noon");
        h.assertTrue("00:00".equals(NixieClockBlockEntity.formatTime(18000, true)), "18000 ticks should be midnight");
        h.assertTrue("12:00".equals(NixieClockBlockEntity.formatTime(18000, false)), "12h midnight should be 12:00");
        h.assertTrue("1:30".equals(NixieClockBlockEntity.formatTime(19500, false)), "12h conversion should keep minutes");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void matchesCreateCuckooChimeWindows(GameTestHelper h) {
        h.assertTrue(NixieClockBlockEntity.chimeSlot(6000) == 0, "noon chime window missing");
        h.assertTrue(NixieClockBlockEntity.chimeSlot(6080) == 0, "noon five-minute window too short");
        h.assertTrue(NixieClockBlockEntity.chimeSlot(6100) == -1, "noon chime window too long");
        // 18:32 is 12,000 ticks after 06:00 plus roughly 533 ticks into the hour.
        h.assertTrue(NixieClockBlockEntity.chimeSlot(12534) == 1, "dusk chime window missing");
        h.assertTrue(NixieClockBlockEntity.chimeSlot(12600) == -1, "dusk chime window too long");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void storesDyeAndHourMode(GameTestHelper h) {
        BlockPos relative = new BlockPos(2, 1, 2);
        h.setBlock(relative, ModBlocks.NIXIE_CLOCK.get().defaultBlockState());
        BlockPos absolute = h.absolutePos(relative);
        h.assertTrue(h.getLevel().getBlockEntity(absolute) instanceof NixieClockBlockEntity,
                "nixie clock did not create its block entity");
        NixieClockBlockEntity clock = (NixieClockBlockEntity) h.getLevel().getBlockEntity(absolute);
        clock.setColor(DyeColor.CYAN);
        clock.toggleHourMode();
        clock.toggleMuted();
        h.assertTrue(clock.color() == DyeColor.CYAN, "clock did not retain dye colour");
        h.assertTrue(!clock.twentyFourHour(), "clock did not toggle into 12-hour mode");
        h.assertTrue(clock.muted(), "clock did not enter muted state");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void copycatClockSamplesPersistsAndResets(GameTestHelper h) {
        var level = h.getLevel();
        var relative = new BlockPos(2, 1, 2);
        var pos = h.absolutePos(relative);
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var sample = new ItemStack(Blocks.OXIDIZED_COPPER);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        for (var block : java.util.List.of(ModBlocks.NIXIE_CLOCK.get(), ModBlocks.ANDESITE_NIXIE_CLOCK.get(),
                ModBlocks.COPYCAT_NIXIE_CLOCK.get())) {
            h.setBlock(relative, block.defaultBlockState());
            var state = level.getBlockState(pos);
            var clock = (NixieClockBlockEntity) level.getBlockEntity(pos);
            h.assertTrue(clock != null && clock.getType().isValid(state), "Missing clock entity for " + block);
            player.setItemInHand(InteractionHand.MAIN_HAND, sample);
            state.useItemOn(sample, level, player, InteractionHand.MAIN_HAND, hit);
            if (block != ModBlocks.COPYCAT_NIXIE_CLOCK.get()) {
                h.assertTrue(clock.casingMaterial().isAir(), "Fixed casing accepted a sample");
                continue;
            }
            h.assertTrue(clock.casingMaterial().is(Blocks.OXIDIZED_COPPER) && sample.getCount() == 1,
                    "Copycat clock should sample a block without consuming it");
            clock.setColor(DyeColor.CYAN);
            clock.toggleMuted();
            var saved = clock.saveWithoutMetadata(level.registryAccess());
            var restored = new NixieClockBlockEntity(pos, state);
            restored.loadWithComponents(saved, level.registryAccess());
            h.assertTrue(restored.casingMaterial().is(Blocks.OXIDIZED_COPPER) && restored.color() == DyeColor.CYAN
                    && restored.muted(), "Loading lost the clock casing or settings");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            state.useWithoutItem(level, player, hit);
            h.assertTrue(clock.casingMaterial().isAir() && clock.muted(), "Reset must only clear the casing");
        }
        h.succeed();
    }

    private NixieClockGameTests() {
    }
}
