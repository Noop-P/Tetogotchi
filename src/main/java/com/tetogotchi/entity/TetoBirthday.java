package com.tetogotchi.entity;

import com.tetogotchi.BirthdayConfig;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.rule.GameRules;

import java.time.LocalDate;

/** Recheck the actual floor, permissions and occupants at the frame the cake leaves her hands. */
final class TetoBirthday {
    private static final int DURATION = 56;
    private final TetoEntity teto;
    private int givenYear, currentYear;
    private int quietTicks;
    private BlockPos target;

    TetoBirthday(TetoEntity teto) { this.teto = teto; }

    void calendar(LocalDate date) {
        currentYear = BirthdayConfig.matches(date) ? date.getYear() : 0;
        teto.getDataTracker().set(TetoEntity.PARTY_HAT, currentYear > 0);
        if (currentYear == 0) target = null;
    }

    private boolean available(ServerWorld world, ServerPlayerEntity owner, BlockPos pos) {
        if (!world.isChunkLoaded(ChunkPos.toLong(pos)) || !world.isInBuildLimit(pos) || !world.getWorldBorder().contains(pos)
                || !pos.isWithinDistance(teto.getEntityPos(), 2.1) || !owner.canInteractWithBlockAt(pos, 0)
                || !owner.canModifyBlocks() || !owner.canModifyAt(world, pos) || !world.canEntityModifyAt(owner, pos)
                || !world.canEntityModifyAt(teto, pos) || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)
                || !world.isAir(pos) || !world.isAir(pos.up()) || !world.isSpaceEmpty(null, new Box(pos))
                || !world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP)
                || !Blocks.CAKE.getDefaultState().canPlaceAt(world, pos)
                || !owner.canPlaceOn(pos.down(), Direction.UP, new ItemStack(Items.CAKE))) return false;
        for (Direction side : Direction.Type.HORIZONTAL) {
            BlockPos adjacent = pos.offset(side);
            if (!world.isChunkLoaded(ChunkPos.toLong(adjacent)) || world.getBlockState(adjacent).getBlock() instanceof DoorBlock) return false;
        }
        return world.raycast(new RaycastContext(teto.getEyePos(), pos.toCenterPos(), RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, teto)).getType() == HitResult.Type.MISS;
    }

    void tick(ServerPlayerEntity owner) {
        if (BirthdayConfig.pending() && !BirthdayConfig.awaitingReply()) {
            if (teto.progression.getLevel(com.tetogotchi.progression.SkillBranch.FRIENDSHIP)<2
                    || teto.age<200 || teto.squaredDistanceTo(owner)>16 || teto.isBusyWithAction() || teto.visualAction().isWork()
                    || teto.dialogue.busy() || teto.wantsSpace() || !teto.newYear.host(owner) || !teto.routine.safe(owner)
                    || owner.isUsingItem() || owner.currentScreenHandler!=owner.playerScreenHandler || !owner.isOnGround() || !teto.isOnGround()) {
                quietTicks=0;
            } else if (++quietTicks>=60) {
                quietTicks=0;
                BirthdayConfig.prompt(true);
                TetoDialogue.tell(owner,"birthday_ask");
                teto.dialogue.pause();
            }
        }
        if (givenYear >= currentYear) return;
        if (!teto.sharedSafe(owner) || teto.squaredDistanceTo(owner) > 16 || !teto.canSee(owner)
                || !teto.isOnGround() || teto.isOnFire() || owner.isOnFire() || teto.hurtTime > 0 || owner.hurtTime > 0) {
            target = null;
            return;
        }
        ServerWorld world = owner.getEntityWorld();
        if (target == null) {
            if (teto.age % 60 != 0 || teto.isBusyWithAction() || teto.visualAction().isWork() || teto.dialogue.busy()) return;
            BlockPos feet = teto.getBlockPos();
            for (BlockPos pos : BlockPos.iterateOutwards(feet, 1, 0, 1)) {
                if (feet.equals(pos) || !available(world, owner, pos)) continue;
                target = pos.toImmutable();
                teto.getNavigation().stop();
                teto.showWork(TetoAction.BIRTHDAY_CAKE, DURATION, new ItemStack(Items.CAKE));
                break;
            }
        }
        if (target == null) return;
        if (teto.visualAction() != TetoAction.BIRTHDAY_CAKE) { target = null; return; }
        teto.getLookControl().lookAt(target.getX() + .5, target.getY() + .4, target.getZ() + .5);
        if (DURATION - teto.actionTicks() < Math.round(DURATION * TetoAction.BIRTHDAY_CAKE.contact())) return;
        BlockPos pos = target;
        target = null;
        calendar(com.tetogotchi.WinterCalendar.now().toLocalDate());
        if (givenYear >= currentYear || !available(world, owner, pos)
                || !world.setBlockState(pos, Blocks.CAKE.getDefaultState(), Block.NOTIFY_ALL)) return;
        givenYear = currentYear;
        TetoDialogue.tell(owner, "birthday_cake");
        teto.remember("birthday");
        teto.diary.exchange("birthday", "talk.tetogotchi.birthday_cake", Items.CAKE);
        teto.dialogue.pause();
    }

    void write(WriteView view) { view.putInt("BirthdayCakeYear", givenYear); }
    void read(ReadView view) {
        givenYear = Math.clamp(view.getInt("BirthdayCakeYear", 0), 0, 9999);
        target = null;
    }
}
