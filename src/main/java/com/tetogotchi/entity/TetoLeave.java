package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.screen.TetoInventoryScreenHandler;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** TetoBond decides when to leave. The server counts only ticks shared with the owner. */
final class TetoLeave {
    static final int WINDOW = 2400;
    private static final int WAVE = 55;
    private static final int KISS_WINDOW = 100;
    private static final int TURN_TICKS = 36;
    private static final int FORGIVE_TICKS = 40;
    private static final int MAX_WALK = 600;
    private static final int STUCK = 120;
    private static final int[] TURNS = {0, 35, -35, 65, -65, 90, -90};

    private final TetoEntity teto;
    // -1 is inactive. Frame zero is already interactive, including during the wave.
    private int ticks = -1, stoppedAt = -1, readyAt = -1, promptedOwner = -1;
    private int walkFrom = WAVE, stalled, turn, retry;
    private double originX, originZ, farthest;
    private Vec3d heading, lastProgress;
    private BlockPos waypoint;

    TetoLeave(TetoEntity teto) { this.teto = teto; }

    boolean active() { return ticks >= 0; }

    boolean paused() { return stoppedAt >= 0; }

    private boolean together(ServerPlayerEntity owner) {
        return teto.getEntityWorld() == owner.getEntityWorld() && owner.isAlive() && !owner.isSpectator()
                && !owner.isDisconnected() && teto.isAlive() && teto.isOwnerUuid(owner.getUuid())
                && owner.getEntityWorld().getServer().getPlayerManager().getPlayer(owner.getUuid()) == owner;
    }

    boolean respond(ServerPlayerEntity owner, String choice) {
        if (!active() || ticks >= WINDOW || !together(owner) || owner.isSleeping() || choice == null) return false;
        var state = TetoRegistryState.get(owner.getEntityWorld().getServer());
        if (!state.canRespond(teto)) return false;
        switch (choice) {
            case "stay_stop" -> {
                if (paused() || teto.squaredDistanceTo(owner) > 48 * 48 || !teto.canSee(owner)) return false;
                stoppedAt = ticks;
                face(owner);
                teto.setVisualAction(TetoAction.FAREWELL_TURN, TURN_TICKS);
            }
            case "stay_sorry" -> {
                if (!paused() || readyAt >= 0 || !teto.canHug(owner)) return false;
                readyAt = ticks;
                face(owner);
                teto.setVisualAction(TetoAction.FORGIVE, FORGIVE_TICKS);
            }
            case "stay_kiss" -> {
                if (readyAt < 0 || ticks - readyAt >= KISS_WINDOW || !teto.canHug(owner)
                        || !state.cancelDeparture(teto)) return false;
                com.tetogotchi.network.SceneCue.send(owner,teto.getId(),com.tetogotchi.network.SceneCue.CLEAR,0);
                reset();
                teto.setCanPickUpLoot(true);
                teto.clearVisualAction();
                teto.bond.rescued(owner);
                return true;
            }
            default -> { return false; }
        }
        prompt(owner);
        state.saveDeparture(teto);
        return true;
    }

    private void prompt(ServerPlayerEntity owner) {
        promptedOwner = owner.getId();
        if (readyAt >= 0) {
            int remaining = Math.min(WINDOW - ticks, KISS_WINDOW - (ticks - readyAt));
            if (remaining > 0) {
                teto.bond.prompt(owner, remaining == KISS_WINDOW ? "stay_ready" : "stay_now", "stay_kiss");
                com.tetogotchi.network.SceneCue.send(owner,teto.getId(),com.tetogotchi.network.SceneCue.THOUGHT,remaining);
            }
        }
        else if (paused()) teto.bond.prompt(owner, "stay_stopped", "stay_sorry");
        else teto.bond.prompt(owner, "stay_leaving", "stay_stop");
    }

    void tick(ServerPlayerEntity owner) {
        if (!together(owner)) return;
        var world = owner.getEntityWorld();
        if (!active() && !TetoCompanionManager.canStartDeparture(teto, world)) return;
        if (owner.currentScreenHandler instanceof TetoInventoryScreenHandler screen && screen.teto() == teto) {
            owner.closeHandledScreen();
        }
        teto.setPortalCooldown(20);
        teto.setCanPickUpLoot(false);
        if (teto.isLeashed()) teto.detachLeash();
        if (!active()) begin(owner);
        else if (ticks < WINDOW + MAX_WALK) ticks++;
        if (ticks < WINDOW) {
            waitForOwner(world, owner);
            return;
        }
        if (ticks == WINDOW) {
            // The last chance expires even during a conversation. Start a fresh, independent walk.
            stoppedAt = readyAt = -1;
            teto.clearVisualAction();
            teto.getNavigation().stop();
            startRoute(owner);
            teto.bond.prompt(owner, "stay_late", "");
            TetoRegistryState.get(world.getServer()).saveDeparture(teto);
            return;
        }
        var here = teto.getEntityPos();
        double travelled = Math.hypot(here.x - originX, here.z - originZ);
        farthest = Math.max(farthest, travelled);
        // A detour, or a player overtaking Teto, is not a stall. Measure her own recent motion.
        if (here.subtract(lastProgress).horizontalLengthSquared() >= .25) {
            lastProgress = here;
            stalled = 0;
        } else stalled++;
        // Following her cannot reverse the route or prolong it indefinitely.
        if ((travelled >= 64 && teto.getEntityPos().subtract(owner.getEntityPos()).horizontalLengthSquared() >= 64 * 64)
                || travelled >= 96 || stalled >= STUCK || ticks - WINDOW >= MAX_WALK) {
            teto.getNavigation().stop();
            if (retry-- <= 0) {
                retry = 20;
                TetoCompanionManager.finishDeparture(teto);
            }
            return;
        }
        move(world, false);
    }

    private void waitForOwner(ServerWorld world, ServerPlayerEntity owner) {
        if (readyAt >= 0 && ticks - readyAt >= KISS_WINDOW) {
            stoppedAt = readyAt = -1;
            walkFrom = ticks;
            teto.clearVisualAction();
            teto.bond.prompt(owner, "stay_missed", "stay_stop");
            promptedOwner = owner.getId();
            TetoRegistryState.get(world.getServer()).saveDeparture(teto);
        } else if (promptedOwner != owner.getId()) {
            // A reloaded entity has a new network id; the old chat button cannot address it.
            prompt(owner);
        }
        if (paused() || ticks < WAVE) {
            gesture();
            face(owner);
            return;
        }
        if (teto.visualAction() == TetoAction.FAREWELL_WAVE) teto.clearVisualAction();
        int phase = (ticks - walkFrom) % 200;
        if (phase >= 60 || teto.squaredDistanceTo(owner) >= 24 * 24 || !teto.canSee(owner)) {
            face(owner);
            return;
        }
        move(world, true);
    }

    private void begin(ServerPlayerEntity owner) {
        ticks = 0;
        if (teto.isSleeping()) teto.wakeUpFromBed();
        teto.removeAllPassengers();
        if (teto.hasVehicle()) teto.stopRiding();
        teto.stopFlight();
        teto.stopBoost();
        teto.setMode(TetoMode.STAY);
        teto.restTicks = 0;
        teto.setSprinting(false);
        teto.dialogue.pause();
        startRoute(owner);
        TetoDialogue.tell(owner, "farewell");
        teto.diary.exchange("farewell", "talk.tetogotchi.farewell");
        teto.diary.note("farewell");
        prompt(owner);
        if (!teto.tetoInventory().findBackpack(teto::personalBook).isEmpty()) teto.diary.tick(owner);
        TetoCompanionManager.startDeparture(teto);
    }

    private void startRoute(ServerPlayerEntity owner) {
        waypoint = null;
        turn = retry = stalled = 0;
        farthest = 0;
        originX = teto.getX();
        originZ = teto.getZ();
        lastProgress = teto.getEntityPos();
        var away = teto.getEntityPos().subtract(owner.getEntityPos()).multiply(1, 0, 1);
        heading = away.horizontalLengthSquared() < .01 ? Vec3d.fromPolar(0, owner.getYaw()) : away.normalize();
        if (ticks == WINDOW) {
            // Prefer a bearing with room for the entire exit, even at a small simulation distance.
            // These are presence checks only; the actual searches stay local.
            for (int angle : TURNS) {
                var candidate = heading.rotateY((float) Math.toRadians(angle));
                if (available(owner.getEntityWorld(), BlockPos.ofFloored(lastProgress.add(candidate.multiply(68))))) {
                    heading = candidate;
                    break;
                }
            }
        }
    }

    private void gesture() {
        if (readyAt >= 0) clip(TetoAction.FORGIVE, FORGIVE_TICKS, ticks - readyAt);
        else if (paused()) clip(TetoAction.FAREWELL_TURN, TURN_TICKS, ticks - stoppedAt);
        else if (ticks < WAVE) clip(TetoAction.FAREWELL_WAVE, WAVE, ticks);
    }

    private void clip(TetoAction action, int total, int elapsed) {
        if (elapsed >= total) {
            if (teto.visualAction() == action) teto.clearVisualAction();
            return;
        }
        if (teto.visualAction() != action || teto.actionTotalTicks() != total) teto.setVisualAction(action, total);
        teto.tracker().set(TetoEntity.ACTION_TICKS, total - elapsed);
    }

    private void face(ServerPlayerEntity owner) {
        teto.getNavigation().stop();
        teto.setVelocity(0, teto.getVelocity().y, 0);
        float yaw = (float) Math.toDegrees(Math.atan2(teto.getZ() - owner.getZ(), teto.getX() - owner.getX())) + 90;
        teto.setYaw(MathHelper.stepUnwrappedAngleTowards(teto.getYaw(), yaw, 14));
        teto.setBodyYaw(teto.getYaw());
        teto.setHeadYaw(MathHelper.stepUnwrappedAngleTowards(teto.getHeadYaw(), yaw, 20));
        teto.getLookControl().lookAt(owner, 30, 25);
    }

    private void move(ServerWorld world, boolean slow) {
        var navigation = teto.getNavigation();
        if (!slow && stalled > 0 && stalled % 24 == 0) {
            navigation.stop();
            waypoint = null;
            turn = (turn + 1) % TURNS.length;
        }
        var here = teto.getEntityPos();
        if (waypoint != null && (waypoint.isWithinDistance(here, 1.35)
                || Vec3d.ofBottomCenter(waypoint).subtract(here).dotProduct(heading) < -.75)) {
            waypoint = null;
            turn = 0;
        }
        if (!navigation.isIdle()) {
            var path = navigation.getCurrentPath();
            if (waypoint != null && path != null && waypoint.equals(path.getTarget()) && available(world, waypoint)) return;
            navigation.stop(); // A goal or a delayed vanilla recalculation replaced the departure path.
        }
        if (retry > 0) {
            retry--;
            return;
        }
        if (waypoint == null) {
            var step = heading.rotateY((float) Math.toRadians(TURNS[turn])).multiply(turn == 0 ? 8 : 5);
            waypoint = landing(world, BlockPos.ofFloored(here.add(step)));
        }
        // One bounded search per attempt. The three-argument overload limits the pathfinder's range.
        if (waypoint != null && waypoint.isWithinDistance(here, 12) && available(world, waypoint)) {
            var path = navigation.findPathTo(waypoint, 0, 12);
            if (path != null && path.reachesTarget() && waypoint.equals(path.getTarget())) {
                boolean safe = true;
                for (int i = 0; i < path.getLength(); i++) {
                    var pos = path.getNodePos(i);
                    if (!available(world, pos)) {
                        safe = false;
                        break;
                    }
                    var block = world.getBlockState(pos);
                    if (block.isOf(Blocks.NETHER_PORTAL) || block.isOf(Blocks.END_PORTAL) || block.isOf(Blocks.END_GATEWAY)) {
                        safe = false;
                        break;
                    }
                }
                double speed = slow ? (ticks < WAVE + 60 ? .66 : .36) : 1.0;
                if (safe && navigation.startMovingAlong(path, speed)) return;
            }
        }
        waypoint = null;
        turn = (turn + 1) % TURNS.length;
        retry = 5;
    }

    private static boolean available(ServerWorld world, BlockPos pos) {
        return world.getWorldBorder().contains(pos) && world.shouldTickEntityAt(pos)
                && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static BlockPos landing(ServerWorld world, BlockPos target) {
        if (!available(world, target)) return null;
        for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            var feet = target.up(dy);
            if (!world.isInBuildLimit(feet.up()) || !world.isInBuildLimit(feet.down())) continue;
            var floor = world.getBlockState(feet.down());
            if (floor.isSolidBlock(world, feet.down()) && !TetoFluidEscapeGoal.hazardous(floor)
                    && world.getBlockState(feet).isAir() && world.getBlockState(feet.up()).isAir()) return feet;
        }
        return null;
    }

    void write(WriteView view) {
        if (!active()) return;
        view.putInt("TetoLeaveTicks", ticks);
        if (paused()) view.putInt("TetoLeaveStopped", stoppedAt);
        if (readyAt >= 0) view.putInt("TetoLeaveReady", readyAt);
        view.putInt("TetoLeaveWalkFrom", walkFrom);
        view.putDouble("TetoLeaveX", originX);
        view.putDouble("TetoLeaveZ", originZ);
        view.put("TetoLeaveHeading", Vec3d.CODEC, heading);
        view.put("TetoLeaveProgress", Vec3d.CODEC, lastProgress);
        view.putDouble("TetoLeaveDistance", farthest);
        view.putInt("TetoLeaveStalled", stalled);
        view.putInt("TetoLeaveTurn", turn);
        view.putInt("TetoLeaveRetry", retry);
        if (waypoint != null) view.put("TetoLeaveTarget", BlockPos.CODEC, waypoint);
    }

    private void reset() {
        ticks = stoppedAt = readyAt = promptedOwner = -1;
        walkFrom = WAVE;
        retry = stalled = turn = 0;
        waypoint = null;
        heading = lastProgress = null;
        farthest = 0;
    }

    void read(ReadView view) {
        int previousOwner = promptedOwner;
        reset();
        ticks = Math.clamp(view.getInt("TetoLeaveTicks", -1), -1, WINDOW + MAX_WALK);
        if (!active()) return;
        promptedOwner = previousOwner;
        if (ticks < WINDOW) {
            int stop = view.getInt("TetoLeaveStopped", -1);
            int ready = view.getInt("TetoLeaveReady", -1);
            if (stop >= 0 && stop <= ticks) {
                stoppedAt = stop;
                if (ready >= stop && ready <= ticks) readyAt = ready;
            }
            gesture();
        }
        walkFrom = Math.clamp(view.getInt("TetoLeaveWalkFrom", WAVE), WAVE, Math.max(WAVE, ticks));
        originX = view.getDouble("TetoLeaveX", teto.getX());
        originZ = view.getDouble("TetoLeaveZ", teto.getZ());
        if (!Double.isFinite(originX) || Math.abs(originX) > 30_000_000) originX = teto.getX();
        if (!Double.isFinite(originZ) || Math.abs(originZ) > 30_000_000) originZ = teto.getZ();
        heading = view.read("TetoLeaveHeading", Vec3d.CODEC)
                .filter(v -> v.y == 0 && Math.abs(v.lengthSquared() - 1) < .001)
                .orElseGet(() -> Vec3d.fromPolar(0, teto.getYaw()));
        lastProgress = view.read("TetoLeaveProgress", Vec3d.CODEC).filter(TetoEntity::isFinite).orElse(teto.getEntityPos());
        farthest = Math.clamp(view.getDouble("TetoLeaveDistance", 0), 0, 96);
        if (!Double.isFinite(farthest)) farthest = 0;
        stalled = Math.clamp(view.getInt("TetoLeaveStalled", 0), 0, STUCK);
        turn = Math.clamp(view.getInt("TetoLeaveTurn", 0), 0, TURNS.length - 1);
        retry = Math.clamp(view.getInt("TetoLeaveRetry", 0), 0, 20);
        waypoint = view.read("TetoLeaveTarget", BlockPos.CODEC).orElse(null);
    }
}
