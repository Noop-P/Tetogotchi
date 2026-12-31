package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.WinterCalendar;
import it.unimi.dsi.fastutil.ints.IntList;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FireworkExplosionComponent;
import net.minecraft.component.type.FireworksComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.List;

/** The visible launch rack and the rocket entities share one ground anchor. */
public final class TetoFireworks {
    public static final String TAG = "tetogotchi.celebration";
    public static final int COUNT = 4, DURATION = 190, IGNITION = 72, LIFT_OFF = 110, INTERVAL = DURATION - 15;
    public static final double FORWARD = .82, SPACING = .155, STAND = .14, FUSE_SIDE = .32, FUSE_HEIGHT = .24;
    public static final double RETREAT = 1.25;
    private final TetoEntity teto;
    private long deadline, preparation, nextCheck, lastShow, lastAttempt, nextManual;
    private int launched, fuseTicks;
    private long manualUntil;
    final FireworkAid aid;
    private Vec3d start, pad, across, forward;
    private boolean lit, festive, special;
    private int current, walkStep, consent;
    private boolean sideHint;
    private enum Stage { SOLO, TREAT, REST, RISE, WALK, TOGETHER, CHEER }
    private Stage stage = Stage.SOLO;

    TetoFireworks(TetoEntity teto) { this.teto = teto; aid = new FireworkAid(teto); }

    static void register() {
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (hand != Hand.MAIN_HAND || player.isSpectator() || hit.getSide() != Direction.UP) return ActionResult.PASS;
            for (var pet : world.getEntitiesByClass(TetoEntity.class, player.getBoundingBox().expand(6),
                    p -> p.fireworkRack() > 0 && p.isOwner(player) && p.burnHand().wrapped() && p.visualAction()!=TetoAction.LIGHT_FIREWORKS)) {
                var pos = pet.fireworkPad();
                if (hit.getPos().squaredDistanceTo(pos) > .49) continue;
                if (player instanceof ServerPlayerEntity owner && owner.canInteractWithBlockAt(hit.getBlockPos(), 0))
                    pet.fireworks.ignite(owner, hit.getPos());
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });
    }

    private void ignite(ServerPlayerEntity owner, Vec3d hit) {
        if (start == null || stage != Stage.TOGETHER || !aid.ready() || fuseTicks != 0 || !ready(owner)
                || !clear(owner.getEntityWorld()) || owner.getEntityPos().squaredDistanceTo(pad) > 4
                || !teto.isOwner(owner) || hit.squaredDistanceTo(pad) > .49 || launched < 1 || launched >= COUNT
                || teto.visualAction() == TetoAction.BURN_WATCH) return;
        fuseTicks = 14;
        teto.setVisualAction(TetoAction.BURN_WATCH, 56);
        owner.swingHand(Hand.MAIN_HAND, true);
        owner.getEntityWorld().playSound(null,pad.x,pad.y+FUSE_HEIGHT,pad.z,SoundEvents.ITEM_FLINTANDSTEEL_USE,SoundCategory.PLAYERS,.8F,1);
    }

    private boolean ready(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        return world.getRegistryKey() == World.OVERWORLD && teto.newYear.host(owner)
                && teto.sharedSafe(owner) && teto.canSee(owner) && !teto.wantsSpace() && !teto.isOnFire() && !owner.isOnFire()
                && teto.hurtTime == 0 && owner.hurtTime == 0 && !teto.isTouchingWater() && teto.isOnGround()
                && !teto.solitude.active() && !teto.bond.leaving() && !teto.isTired();
    }

    private boolean clear(ServerWorld world) {
        return clear(world, start);
    }

    private boolean clear(ServerWorld world, Vec3d expected) {
        if (teto.getEntityPos().squaredDistanceTo(expected) > .018) return false;
        var area = new Box(pad.add(-.37, .015, -.37),pad.add(.37, 1.9, .37));
        if (!world.getWorldBorder().contains(area) || !world.isSpaceEmpty(null, area)
                || !world.getOtherEntities(teto, area.stretch(0, 24, 0),
                e -> e.isAlive() && !e.isSpectator() && (e instanceof LivingEntity || e.isPushable())).isEmpty()) return false;
        for (int i=0; i<COUNT; i++) {
            var p = BlockPos.ofFloored(socket(i).add(0,.02,0));
            if (!world.isChunkLoaded(p) || !world.isInBuildLimit(p.up(25)) || !world.isSkyVisible(p)
                    || !world.getBlockState(p.down()).isSideSolidFullSquare(world,p.down(),Direction.UP)
                    || world.getBlockState(p.down()).isOf(Blocks.MAGMA_BLOCK)) return false;
            for (int dy=0; dy<=25; dy++) if (!world.isAir(p.up(dy))) return false;
        }
        return true;
    }

    private Vec3d socket(int index) { return pad.add(across.multiply(index - 1.5)); }

    private void anchor(float yaw) {
        forward = Vec3d.fromPolar(0, yaw).normalize();
        across = new Vec3d(forward.z,0,-forward.x).multiply(SPACING);
        pad = start.add(forward.multiply(FORWARD));
    }

    private void syncRack(float yaw, boolean coat) {
        BlockPos block = BlockPos.ofFloored(pad);
        var tracker = teto.getDataTracker();
        tracker.set(TetoEntity.RACK_BLOCK, block);
        tracker.set(TetoEntity.RACK_LOCAL, pad.subtract(Vec3d.of(block)).toVector3f());
        tracker.set(TetoEntity.FIREWORK_YAW, yaw);
        tracker.set(TetoEntity.FIREWORK_COAT, coat);
        tracker.set(TetoEntity.FIREWORK_RACK, COUNT - launched);
        tracker.set(TetoEntity.FIREWORK_SCENE, true);
    }

    private boolean begin(ServerPlayerEntity owner, long time, long now, boolean surprise) {
        if (start!=null || aid.busy() || !ready(owner) || teto.isBusyWithAction() || teto.visualAction().isWork()
                || teto.dialogue.otherQuestion() || Math.abs(teto.getY()-Math.rint(teto.getY()))>.03) return false;
        start = teto.getEntityPos();
        float towards = (float)Math.toDegrees(Math.atan2(teto.getX()-owner.getX(),owner.getZ()-teto.getZ()));
        for (int offset : new int[]{68,-68,0,110,-110,180}) {
            float angle = towards + offset;
            anchor(angle);
            if (!clear(owner.getEntityWorld())) continue;
            special = surprise;
            festive = !special && (time != 0 || WinterCalendar.festive(WinterCalendar.now().toLocalDate()));
            if (!FireworkPath.clear(teto,owner.getEntityWorld(),start,forward)) continue;
            deadline = time;
            preparation = time == 0 ? 0 : time - now;
            if (time != 0) lastAttempt = time;
            launched = 0;
            walkStep = consent = 0;
            sideHint = false;
            stage = Stage.SOLO;
            syncRack(angle, TetogotchiConfig.get().winterSnow && WinterCalendar.snowy(WinterCalendar.now().toLocalDate()));
            prepare();
            teto.getNavigation().stop();
            teto.syncToOwner(owner);
            return true;
        }
        start = null;
        return false;
    }

    boolean canOffer(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        return start == null && !aid.busy() && world.getTime() >= nextManual && ready(owner) && world.isSkyVisible(teto.getBlockPos());
    }

    boolean surprise(ServerPlayerEntity owner) { return canOffer(owner) && begin(owner,0,0,true); }
    boolean active() { return start!=null; }

    private void prepare() {
        current = launched;
        lit = false;
        int hand = festive ? ignitionHand(current,teto.getRandom().nextInt(100),teto.getRandom().nextBoolean()) : 0;
        teto.getDataTracker().set(TetoEntity.FUSE_HAND,hand);
        teto.setVisualAction(TetoAction.LIGHT_FIREWORKS,DURATION);
        if (current > 0) teto.getDataTracker().set(TetoEntity.ACTION_TICKS,INTERVAL);
    }

    static int ignitionHand(int index, int roll, boolean left) {
        return FireworkAid.burns(index,roll) ? (left ? 1 : -1) : 0;
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (!teto.isOwner(owner)) return false;
        if (aid.chat(owner,text)) return true;
        if (stage == Stage.CHEER && (text.equals("не целуй") || text.equals("без поцелуя") || text.equals("no kiss"))) {
            if (consent>0) { consent = -1; note("no_kiss"); }
            return true;
        }
        if (start!=null && (text.equals("отмена") || text.equals("стоп") || text.equals("stop"))) { cancel(); return true; }
        if (!text.equals("салют") && !text.equals("запусти фейерверки") && !text.equals("фейерверк") && !text.equals("fireworks")) return false;
        request(owner);
        return true;
    }

    void request(ServerPlayerEntity owner) {
        long time = owner.getEntityWorld().getTime();
        if (!teto.isOwner(owner) || start!=null || time<nextManual) return;
        if (!WinterCalendar.festive(WinterCalendar.now().toLocalDate()) && !teto.partyHat()) TetoDialogue.tell(owner,"fireworks_date");
        else if (!begin(owner,0,0,false)) TetoDialogue.tell(owner,"fireworks_space");
        else nextManual = time + 1200;
    }

    void cancel() {
        start = null;
        stage = Stage.SOLO;
        consent = walkStep = 0;
        fuseTicks = 0;
        aid.disarm();
        teto.getDataTracker().set(TetoEntity.FUSE_HAND,0);
        teto.getDataTracker().set(TetoEntity.FIREWORK_RACK,0);
        teto.getDataTracker().set(TetoEntity.FIREWORK_SCENE,false);
        switch (teto.visualAction()) {
            case BURN_FLINCH, BURN_REST, BURN_RISE, BURN_RETURN, BURN_CHEER -> teto.clearVisualAction();
            default -> { }
        }
        if (teto.visualAction()==TetoAction.BURN_WATCH || teto.visualAction()==TetoAction.BURN_CRADLE) teto.clearVisualAction();
        if (teto.visualAction()==TetoAction.LIGHT_FIREWORKS) teto.clearVisualAction();
    }

    boolean movingRecoil() {
        return stage == Stage.TREAT && aid.recoiling() && teto.visualAction() == TetoAction.BURN_FLINCH
                && teto.actionTotalTicks() - teto.actionTicks() < FireworkPath.TOUCHDOWN;
    }

    void kissFirst(ServerPlayerEntity owner) {
        if (stage == Stage.CHEER && consent == 1 && teto.sharedSafe(owner,2) && teto.canHug(owner) && teto.dialogue.canKiss()) consent = 3;
    }

    boolean answerKiss(ServerPlayerEntity owner, String choice) {
        if (stage != Stage.CHEER || consent != 1 || !teto.sharedSafe(owner,2) || !teto.canSee(owner)) return false;
        if (choice.equals("burn_no")) { consent = -1; note("no_kiss"); }
        else if (choice.equals("burn_yes") && teto.dialogue.canKiss()) consent = 2;
        else return false;
        return true;
    }

    private void note(String key) { teto.diary.exchange("burn", "diary.tetogotchi.burn_"+key); }

    private void cheer(ServerPlayerEntity owner) {
        stage = Stage.CHEER;
        teto.setVisualAction(TetoAction.BURN_CHEER, 80);
        note("finale");
        TetoDialogue.tell(owner,"burn_finale");
        if (teto.dialogue.canKiss()) {
            consent = 1;
            aid.askKiss(owner);
        }
    }

    private void handoff(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        if (!teto.sharedSafe(owner, 80) || teto.hurtTime != 0 || teto.isOnFire() || teto.isTouchingWater()
                || world.getTime() >= manualUntil || !aid.busy() || aid.sore()) { cancel(); return; }
        teto.getNavigation().stop();
        teto.setVelocity(0,teto.getVelocity().y,0);
        teto.setBodyYaw(teto.fireworkYaw());
        var action = teto.visualAction();
        int elapsed = teto.actionTotalTicks() - teto.actionTicks();
        if (aid.recoiling()) {
            if (action != TetoAction.BURN_FLINCH) { cancel(); return; }
            if (elapsed >= 4 && elapsed <= FireworkPath.TOUCHDOWN
                    && !FireworkPath.step(teto,FireworkPath.jump(start,forward,elapsed),elapsed==FireworkPath.TOUCHDOWN)) {
                cancel(); return;
            }
            if (elapsed >= FireworkPath.SEATED) aid.landed(owner);
            return;
        }
        if (!teto.isOnGround() || teto.squaredDistanceTo(start)>5.3) { cancel(); return; }
        boolean close = owner.isOnGround() && teto.squaredDistanceTo(owner)<=4 && teto.canSee(owner) && !owner.isOnFire();
        switch (stage) {
            case TREAT -> {
                if (teto.busyPose()) return;
                if (aid.ready() && close) {
                    stage = Stage.REST;
                    teto.setVisualAction(TetoAction.BURN_REST, 200);
                } else teto.setVisualAction(TetoAction.BURN_CRADLE, 40);
            }
            case REST -> {
                if (action != TetoAction.BURN_REST) { cancel(); return; }
                if (!close) { stage = Stage.TREAT; teto.setVisualAction(TetoAction.BURN_CRADLE,40); return; }
                if (elapsed >= 200) {
                    note("silence");
                    if (launched==COUNT) {
                        note("home");
                        TetoDialogue.tell(owner,"burn_empty");
                        teto.newYear.afterBurn();
                    } else TetoDialogue.tell(owner,"burn_your_turn");
                    stage = Stage.RISE;
                    teto.setVisualAction(TetoAction.BURN_RISE, 24);
                }
            }
            case RISE -> {
                if (action != TetoAction.BURN_RISE) { cancel(); return; }
                if (teto.actionTicks()>0) return;
                if (launched == COUNT) { cancel(); return; }
                stage = Stage.WALK;
                teto.setVisualAction(TetoAction.BURN_RETURN, FireworkPath.STEPS);
            }
            case WALK -> {
                if (action != TetoAction.BURN_RETURN) { cancel(); return; }
                var next = start.subtract(forward.multiply(2.0 * (1 - (walkStep + 1.0) / FireworkPath.STEPS)));
                var delta = owner.getEntityPos().subtract(teto.getEntityPos());
                double side = -teto.burnHand().side * delta.dotProduct(across) / SPACING;
                double lead = delta.dotProduct(forward);
                boolean beside = side>=.62 && side<=1.39 && Math.abs(delta.y)<.2;
                if (close && !beside && !sideHint) {
                    sideHint = true;
                    TetoDialogue.tell(owner,teto.burnHand().side>0 ? "burn_take_right" : "burn_take_left");
                }
                boolean advanced = close && beside && lead>=-.07 && lead<=1.12 && !owner.isSneaking()
                        && FireworkPath.step(teto,next,true);
                if (advanced) walkStep++;
                if (walkStep < FireworkPath.STEPS) {
                    teto.getDataTracker().set(TetoEntity.ACTION_TICKS, FireworkPath.STEPS-walkStep);
                } else {
                    stage = Stage.TOGETHER;
                    walkStep = 0;
                    note(teto.burnHand().side>0 ? "walk_right" : "walk_left");
                    teto.setVisualAction(TetoAction.BURN_CRADLE,64);
                    TetoDialogue.tell(owner,"burn_light");
                }
            }
            case TOGETHER -> {
                if (fuseTicks > 0) {
                    if (!close || !ready(owner) || !clear(world) || action != TetoAction.BURN_WATCH) { cancel(); return; }
                    Vec3d flame = socket(launched);
                    world.spawnParticles(ParticleTypes.FLAME,flame.x,flame.y+FUSE_HEIGHT,flame.z,1,.01,.01,.01,.01);
                    if (--fuseTicks == 0) {
                        if (!launch(world, launched)) { cancel(); return; }
                        current = launched++;
                        teto.getDataTracker().set(TetoEntity.FIREWORK_RACK, COUNT - launched);
                        note("together_"+launched);
                    }
                } else if (!teto.busyPose()) {
                    if (launched == COUNT) cheer(owner);
                    else teto.setVisualAction(TetoAction.BURN_CRADLE, 64);
                }
            }
            case CHEER -> {
                if (!close || owner.isSneaking()) consent = -1;
                if (action != TetoAction.BURN_CHEER || teto.actionTicks()==0) {
                    int choice = action == TetoAction.BURN_CHEER ? consent : 0;
                    cancel();
                    if (choice == 2) teto.romance.afterFireworks(owner);
                    else if (choice == 3) teto.romance.response.start(owner,TetoAction.FIREWORK_KISS);
                }
            }
            default -> throw new IllegalStateException("Unexpected shared launch phase");
        }
    }

    void tick(ServerPlayerEntity owner) {
        aid.tick(owner);
        if (start != null && stage != Stage.SOLO) { handoff(owner); return; }
        var local = java.time.ZonedDateTime.now(WinterCalendar.localClock());
        long now = local.toInstant().toEpochMilli();
        if (start==null) {
            if (now < nextCheck && nextCheck - now <= 1000 || !TetogotchiConfig.get().newYearFireworks) return;
            long target = WinterCalendar.midnight(local);
            long until = target - now;
            nextCheck = now + (until > 12000 || until < 0 ? 1000 : 100);
            if (target <= lastAttempt || until > 5500 || until < 3750 || !begin(owner,target,now,false)) return;
        }
        if (teto.visualAction()!=TetoAction.LIGHT_FIREWORKS || !ready(owner)) { cancel(); return; }
        float angle = teto.fireworkYaw();
        teto.getNavigation().stop();
        teto.setVelocity(0,teto.getVelocity().y,0);
        teto.setBodyYaw(angle); teto.setHeadYaw(angle); teto.setYaw(angle);
        int elapsed = DURATION - teto.actionTicks();
        if (deadline!=0 && !TetogotchiConfig.get().newYearFireworks) { cancel(); return; }
        if (deadline!=0 && launched==0) {
            if (WinterCalendar.midnight(local)!=deadline) { cancel(); return; }
            int phase = preparationPhase(deadline-now,preparation);
            if (phase < 0 || phase < elapsed-2 || phase > elapsed+6) { cancel(); return; }
            elapsed = phase;
            teto.getDataTracker().set(TetoEntity.ACTION_TICKS,DURATION-elapsed);
        }
        var world = owner.getEntityWorld();
        // Only a successful, uninjured lift-off owns the walk. The rack and fuse stay at the original anchor.
        if (launched > current && elapsed > LIFT_OFF) {
            var previous = FireworkPath.solo(start, forward, elapsed-1);
            var next = FireworkPath.solo(start, forward, elapsed);
            if (!clear(world,previous) || !previous.equals(next) && !FireworkPath.step(teto,next,true)) { cancel(); return; }
        } else if (!clear(world)) { cancel(); return; }
        var fuse = pad.add(across.multiply((teto.fuseHand()>0 ? 1 : -1) * FUSE_SIDE / SPACING)).add(0,FUSE_HEIGHT,0);
        if (!lit && elapsed>=IGNITION) {
            lit=true;
            world.playSound(null,fuse.x,fuse.y,fuse.z,SoundEvents.ITEM_FLINTANDSTEEL_USE,SoundCategory.NEUTRAL,.8F,1);
        }
        if (lit && elapsed<LIFT_OFF && elapsed%2==0 && (teto.fuseHand()==0 || elapsed<84 || elapsed>=108)) {
            world.spawnParticles(ParticleTypes.FLAME,fuse.x,fuse.y,fuse.z,1,.018,.012,.018,.008);
            world.spawnParticles(ParticleTypes.SMOKE,fuse.x,fuse.y+.04,fuse.z,1,.016,.024,.016,.01);
        }
        if (launched == current && elapsed>=LIFT_OFF) {
            if (teto.fuseHand()!=0 && !FireworkPath.clear(teto, world, start, forward)) { cancel(); return; }
            if (!launch(world,launched)) { cancel(); return; }
            teto.getDataTracker().set(TetoEntity.FIREWORK_RACK, COUNT - launched - 1);
            if (launched++==0) {
                if (deadline!=0) lastShow=deadline;
                teto.remember("fireworks");
                boolean surprise = teto.surprise.launched(owner);
                if(!surprise) teto.newYear.rocketLaunched(owner);
                if (teto.fuseHand()==0) {
                    teto.diary.exchange("fireworks","talk.tetogotchi.fireworks_up");
                    TetoDialogue.tell(owner,"fireworks_up");
                }
            }
            if (teto.fuseHand()!=0 && !special) {
                manualUntil = world.getTime() + 4320;
                stage = Stage.TREAT;
                world.spawnParticles(ParticleTypes.SMALL_FLAME,fuse.x,fuse.y+.09,fuse.z,6,.025,.045,.025,.025);
                aid.start(owner);
                note("rocket_"+launched);
                return;
            }
        }
        if (elapsed>=DURATION) {
            if (launched == current+1 && launched < COUNT && teto.squaredDistanceTo(start)<.0004) prepare();
            else cancel();
        }
    }

    static int preparationPhase(long remaining, long duration) {
        if (duration < 3750 || duration > 5500 || remaining > duration || remaining < -1000) return -1;
        return (int)((duration - Math.max(remaining, 0)) * LIFT_OFF / duration);
    }

    private boolean launch(ServerWorld world, int index) {
        var origin=socket(index).add(0,STAND+.42,0);
        var shape = index==1 ? FireworkExplosionComponent.Type.STAR : FireworkExplosionComponent.Type.LARGE_BALL;
        var colors = switch (index) {
            case 0 -> IntList.of(0xff3557,0xffc333);
            case 1 -> IntList.of(0x63cfff,0xe9ffff);
            case 2 -> IntList.of(0xff70ae,0xb590ff);
            default -> IntList.of(0xffdf83,0xfff7ed,0xff436c);
        };
        var burst=new FireworkExplosionComponent(shape,colors,IntList.of(0xffdf9c),true,index!=0);
        var item = new ItemStack(Items.FIREWORK_ROCKET);
        item.set(DataComponentTypes.FIREWORKS,new FireworksComponent(1,List.of(burst)));
        var rocket = new FireworkRocketEntity(world,teto,origin.x,origin.y,origin.z,item);
        rocket.addCommandTag(TAG);
        rocket.setVelocity(0,.055,0);
        return world.spawnEntity(rocket);
    }

    void write(net.minecraft.storage.WriteView view) {
        aid.write(view);
        if (start != null && !special && (stage != Stage.SOLO || launched > 0)) {
            view.put("BurnStand", Vec3d.CODEC, start);
            view.putInt("BurnRemaining", teto.fireworkRack());
            view.putFloat("BurnYaw", teto.fireworkYaw());
            view.putLong("BurnStandUntil", manualUntil);
            view.putString("RackStage",stage.name());
            view.putBoolean("RackCoat",teto.fireworkCoat());
            view.putBoolean("RackFestive",festive);
            view.putInt("RackCurrent",current);
            view.putInt("RackHand",teto.fuseHand());
            view.putInt("RackWalk",walkStep);
            view.putBoolean("RackSideHint",sideHint);
            view.putInt("RackFuse",fuseTicks);
            view.putString("RackPose",teto.visualAction().name());
            view.putInt("RackDuration",teto.actionTotalTicks());
            view.putInt("RackLeft",teto.actionTicks());
        }
        view.putLong("LastNewYearShow",lastShow);
        view.putLong("LastNewYearAttempt",lastAttempt);
        view.putLong("NextManualFireworks",nextManual);
    }

    void read(net.minecraft.storage.ReadView view) {
        lastShow=Math.max(0,view.getLong("LastNewYearShow",0L));
        lastAttempt=Math.max(lastShow,view.getLong("LastNewYearAttempt",0L));
        nextManual=Math.max(0,view.getLong("NextManualFireworks",0L));
        nextCheck=0;
        cancel();
        aid.read(view);
        var origin = view.read("BurnStand", Vec3d.CODEC).orElse(null);
        int remaining = view.getInt("BurnRemaining",0);
        float yaw = view.getFloat("BurnYaw",0);
        var saved = view.getString("RackStage", "");
        Stage restored = null;
        for (var value : Stage.values()) if (value.name().equals(saved)) restored = value;
        if (saved.isEmpty() && remaining>0 && remaining<=2) restored = aid.ready() ? Stage.TOGETHER : Stage.TREAT;
        if (origin == null || !Double.isFinite(origin.lengthSquared()) || !Float.isFinite(yaw) || restored==null
                || remaining < 0 || remaining >= COUNT || restored==Stage.SOLO && aid.busy()
                || restored!=Stage.SOLO && !(aid.ready() || aid.waiting() || aid.recoiling())) { aid.disarm(); return; }
        start = origin;
        anchor(yaw);
        launched = COUNT - remaining;
        special = false;
        stage = restored;
        current = Math.clamp(view.getInt("RackCurrent",launched-1),launched-1,Math.min(launched,COUNT-1));
        festive = view.getBoolean("RackFestive",false);
        lit = view.getInt("RackLeft",0) <= DURATION-IGNITION;
        deadline = 0;
        walkStep = stage == Stage.WALK ? Math.clamp(view.getInt("RackWalk",0),0,FireworkPath.STEPS-1) : 0;
        sideHint = view.getBoolean("RackSideHint",false);
        fuseTicks = stage==Stage.TOGETHER && remaining>0 ? Math.clamp(view.getInt("RackFuse",0),0,14) : 0;
        manualUntil = view.getLong("BurnStandUntil",0);
        syncRack(yaw,view.getBoolean("RackCoat",TetogotchiConfig.get().winterSnow));
        teto.getDataTracker().set(TetoEntity.FUSE_HAND, Math.clamp(view.getInt("RackHand",0),-1,1));
        int duration = Math.clamp(view.getInt("RackDuration",0),0,200);
        String pose = view.getString("RackPose","");
        for (var action : TetoAction.values()) if (duration>0 && action.name().equals(pose)
                && (action==TetoAction.LIGHT_FIREWORKS || action.name().startsWith("BURN_"))) {
            teto.setVisualAction(action,duration);
            teto.getDataTracker().set(TetoEntity.ACTION_TICKS,Math.clamp(view.getInt("RackLeft",0),0,duration));
        }
    }
}
