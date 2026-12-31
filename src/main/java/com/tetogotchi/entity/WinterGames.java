package com.tetogotchi.entity;

import com.tetogotchi.WinterCalendar;
import net.minecraft.entity.EntityStatuses;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** One isolated, interruptible activity. No input, projectile, build permission or motion survives a reload. */
public final class WinterGames {
    private enum Mode { IDLE, SNOW, SELECT, CONFIRM, BUILD, SOLO, PAIR, COCOA, FREE, RESURFACE }
    private static final String TAG = "tetogotchi.snow_play";
    private static final int OWNER = 0, PET = 1;
    private RinkBuild construction;
    private IceRink.Supplies selected;
    private final TetoEntity pet;
    private final Set<UUID> flying = new HashSet<>();
    private Mode mode = Mode.IDLE;
    private UUID participant;
    private SnowRound round;
    private SnowPlay tactics;
    private IceRink site;
    private GlobalPos rink;
    private final RinkSurface.Blades ownerBlades = new RinkSurface.Blades(), petBlades = new RinkSurface.Blades();
    private BlockPos trackCenter;
    private long nextNotice;
    private long began, nextOwner, nextThrow, nextRequest;
    private double angle, radius;
    private int turns, direction;
    private ItemStack cup;
    private int portion;
    private boolean sipping;
    private Vec3d previousLead;
    private Vec3d heading;
    private int side;

    WinterGames(TetoEntity pet) { this.pet = pet; }
    private long now() { return pet.getEntityWorld().getTime(); }
    boolean busy() { return mode != Mode.IDLE; }
    private boolean skating() { return mode == Mode.SOLO || mode == Mode.PAIR || mode == Mode.FREE; }
    public static boolean followingSkater(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.WINTER_GAME)==Mode.FREE.ordinal(); }
    public static boolean snowballFight(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.WINTER_GAME) == Mode.SNOW.ordinal(); }
    public static boolean paired(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.WINTER_GAME) == Mode.PAIR.ordinal(); }
    public static void spin(TetoEntity pet, ServerPlayerEntity owner) {
        if (pet.isOwner(owner) && wearingSkates(owner) && !paired(pet) && owner.squaredDistanceTo(pet) <= 1024)
            pet.winterGames.ownerBlades.spin();
    }
    public static long slipped(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.OWNER_SLIP); }
    public static Optional<BlockPos> building(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.RINK_SITE); }
    public static Optional<BlockPos> decorated(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.RINK_DECOR); }
    public static int facing(TetoEntity pet) { return pet.getDataTracker().get(TetoEntity.RINK_FACING); }

    private void enter(Mode next, ServerPlayerEntity owner) {
        // Only a successfully started game supersedes an unanswered holiday invitation.
        if (mode == Mode.IDLE && pet.newYear.waiting()) pet.newYear.cancel();
        mode = next;
        participant = owner.getUuid();
        began = now();
        pet.getDataTracker().set(TetoEntity.WINTER_GAME, next.ordinal());
        pet.getNavigation().stop();
        pet.dialogue.pause();
    }

    void cancel() {
        if (!busy()) return;
        if (skating() || mode==Mode.SNOW) {
            pet.setVelocity(0, pet.getVelocity().y, 0);
            if (mode == Mode.PAIR && pet.getOwner() instanceof ServerPlayerEntity owner && owner.getUuid().equals(participant)
                    && owner.isOnGround() && owner.hurtTime == 0 && onIce(owner)) velocity(owner, Vec3d.ZERO);
        }
        if (pet.visualAction().isWinterActivity()) pet.clearVisualAction();
        pet.getDataTracker().set(TetoEntity.WINTER_GAME, 0);
        pet.getDataTracker().set(TetoEntity.OWNER_SLIP, -100L);
        pet.getDataTracker().set(TetoEntity.RINK_SITE, Optional.empty());
        if (construction!=null) construction.discard();
        construction=null;
        selected=null;
        flying.clear();
        mode = Mode.IDLE;
        participant = null;
        round = null;
        tactics = null;
        site = null;
        trackCenter = null;
        cup = null;
        sipping = false;
    }

    private boolean safe(ServerPlayerEntity owner) {
        return !owner.isDisconnected() && (!busy() || owner.getUuid().equals(participant) && !pet.newYear.waiting())
                && owner.getEntityWorld().getRegistryKey() == World.OVERWORLD && pet.routine.safe(owner, mode==Mode.BUILD)
                && !pet.isTired() && !pet.isWeakFromHunger() && !pet.wantsSpace() && !pet.solitude.celebrating()
                && !pet.support.busy() && !pet.aid.busy() && !pet.outing.busy() && !pet.routine.busy()
                && !pet.dialogue.otherQuestion() && !owner.isTouchingWater() && !owner.isGliding() && !owner.getAbilities().flying;
    }

    private static boolean inSeason() { return WinterCalendar.snowy(WinterCalendar.now().toLocalDate()); }

    private void finish(ServerPlayerEntity owner) {
        if (mode == Mode.SNOW) {
            owner.sendMessage(Text.translatable("talk.tetogotchi.snow_score", round.score(OWNER), round.score(PET)), false);
            if (round.score(OWNER) + round.score(PET) > 0) pet.remember("snow_play");
        } else if (skating()) {
            if (now() - began >= 80) pet.remember(mode == Mode.SOLO ? "rink_solo" : "rink_pair");
            TetoDialogue.tell(owner, "rink_stop");
        } else if (mode == Mode.COCOA) TetoDialogue.tell(owner, "cocoa_stop");
        else TetoDialogue.tell(owner, "rink_cancel");
        cancel();
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (!pet.isOwner(owner) || owner.getEntityWorld() != pet.getEntityWorld()) return false;
        if (busy() && !owner.getUuid().equals(participant)) cancel();
        if (busy() && (text.equals("стоп") || text.equals("отмена") || text.equals("хватит") || text.equals("stop")
                || text.equals("закончи игру") || text.equals("stop game"))) { finish(owner); return true; }
        if ((mode == Mode.SELECT || mode == Mode.CONFIRM) && (text.equals("каток тут") || text.equals("каток здесь")
                || text.equals("сюда") || text.equals("rink here"))) {
            if (!safe(owner) || !inSeason()) { cancel(); return true; }
            // Re-aiming revokes the previous site even if this attempt is invalid or rate limited.
            if (mode == Mode.CONFIRM) {
                site = null;
                enter(Mode.SELECT, owner);
            }
            if (now() >= nextRequest) { nextRequest = now()+10; select(owner); }
            else TetoDialogue.tell(owner, "rink_aim");
            return true;
        }
        if (text.equals("строй каток здесь") || text.equals("подтверждаю каток") || text.equals("confirm rink")) {
            if (mode != Mode.CONFIRM) {
                if (mode == Mode.SELECT) TetoDialogue.tell(owner, "rink_aim");
                return true;
            }
            if (!safe(owner) || !inSeason() || now()<began || now()-began >= 600 || !site.edge().isWithinDistance(owner.getEntityPos(), 6)
                    || !site.edge().isWithinDistance(pet.getEntityPos(), 6) || !site.clear(owner, pet)) {
                TetoDialogue.tell(owner, "rink_blocked"); cancel(); return true;
            }
            var supplies = IceRink.supplies(pet.tetoInventory());
            if (supplies == null || !supplies.equals(selected)) {
                site = null;
                enter(Mode.SELECT, owner);
                TetoDialogue.tell(owner, "rink_need");
                return true;
            }
            enter(Mode.BUILD, owner);
            construction=new RinkBuild(site,supplies);
            pet.showWork(TetoAction.RINK_SHOVEL, RinkBuild.START, supplies.shovel());
            pet.getDataTracker().set(TetoEntity.RINK_SITE, Optional.of(site.center()));
            return true;
        }
        Mode requested = switch (text) {
            case "обнови лед", "обнови каток", "залей каток заново", "resurface rink" -> Mode.RESURFACE;
            case "снежки", "играть в снежки", "сыграем в снежки", "поиграем в снежки", "snowballs", "snowball fight" -> Mode.SNOW;
            case "построй каток", "построить каток", "сделай каток", "build a rink", "build rink" -> Mode.SELECT;
            case "катайся", "катайся сама", "катаемся отдельно", "skate solo" -> Mode.SOLO;
            case "катаемся вместе", "покатаемся вместе", "кататься вместе", "покатаемся", "skate together" -> Mode.PAIR;
            case "катимся свободно", "свободное катание", "катайся за мной", "free skate", "skate with me" -> Mode.FREE;
            case "горячий шоколад", "выпьем горячий шоколад", "выпьем какао", "hot chocolate", "hot cocoa" -> Mode.COCOA;
            default -> null;
        };
        if (requested == null) return false;
        if (now() < nextRequest) return true;
        nextRequest = now()+10;
        if (!inSeason()) { TetoDialogue.tell(owner, "snow_season"); return true; }
        if (busy() || !safe(owner) || pet.isBusyWithAction() || pet.visualAction().isWork()) {
            TetoDialogue.tell(owner, "snow_busy"); return true;
        }
        if (requested == Mode.RESURFACE) {
            if (rink == null || rink.dimension()!=owner.getEntityWorld().getRegistryKey() || !rink.pos().isWithinDistance(owner.getEntityPos(),17)
                    || facing(pet)<0 || !pet.newYear.host(owner)) { TetoDialogue.tell(owner,"rink_near"); return true; }
            site = new IceRink(rink.pos(), Direction.fromHorizontalQuarterTurns(facing(pet)));
            enter(Mode.RESURFACE,owner);
            pet.showWork(TetoAction.RINK_POUR,36,new ItemStack(Items.WATER_BUCKET));
            return true;
        }
        if (requested == Mode.SNOW) {
            enter(requested, owner);
            round = new SnowRound(began);
            tactics = new SnowPlay(owner);
            nextOwner = began;
            nextThrow = began + 5;
            TetoDialogue.tell(owner, "snow_begin");
        } else if (requested == Mode.SELECT) {
            enter(requested, owner);
            TetoDialogue.tell(owner, "rink_need");
        } else if (requested == Mode.FREE) startFree(owner);
        else if (requested == Mode.COCOA) inviteCocoa(owner);
        else startSkating(owner, requested);
        return true;
    }

    private void select(ServerPlayerEntity owner) {
        selected=IceRink.supplies(pet.tetoInventory());
        if (selected == null) { TetoDialogue.tell(owner, "rink_need"); return; }
        var ray = owner.raycast(owner.getBlockInteractionRange(), 1, false);
        if (!(ray instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || hit.getSide() != Direction.UP
                || !owner.canInteractWithBlockAt(hit.getBlockPos(), 0)) { TetoDialogue.tell(owner, "rink_aim"); return; }
        var candidate = IceRink.fromEdge(hit.getBlockPos(), owner.getHorizontalFacing());
        if (!candidate.clear(owner, pet)) { TetoDialogue.tell(owner, "rink_blocked"); return; }
        site = candidate;
        enter(Mode.CONFIRM, owner);
        site.outline(owner);
        var message=TetoDialogue.line("rink_confirm").append(" " + site.first().toShortString() + " → " + site.last().toShortString());
        var counts=new java.util.LinkedHashMap<net.minecraft.block.Block,Integer>();
        for (var part:selected.walls()) counts.merge(part.block().getBlock(),1,Integer::sum);
        counts.forEach((block,count)->message.append(" · "+count+" × ").append(block.getName()));
        owner.sendMessage(message,false);
    }

    void tick(ServerPlayerEntity owner) {
        boolean sameWorld = owner.getEntityWorld() == pet.getEntityWorld() && owner.getEntityWorld().getRegistryKey() == World.OVERWORLD;
        ownerBlades.sample(owner,pet,owner,sameWorld && (mode == Mode.PAIR || wearingSkates(owner)));
        petBlades.sample(owner,pet,pet,sameWorld && skating());
        if (!busy()) {
            if (pet.age%40==0 && now()>=nextNotice && onIce(pet) && onIce(owner) && pet.squaredDistanceTo(owner)<=6.25
                    && inSeason() && safe(owner) && !pet.isBusyWithAction() && !pet.visualAction().isWork()
                    && !pet.dialogue.busy() && owner.currentScreenHandler==owner.playerScreenHandler) {
                nextNotice=now()+200;
                if (track(owner,true)!=null) {
                    TetoDialogue.tell(owner,"rink_found");
                    pet.dialogue.pause();
                    nextNotice=now()+24000;
                }
            }
            return;
        }
        if (!safe(owner) || now() < began || pet.age % 20 == 0 && !inSeason()) { cancel(); return; }
        int t = (int)(now()-began);
        switch (mode) {
            case SNOW -> snow(owner);
            case SELECT -> { if (t >= 2400) finish(owner); }
            case CONFIRM -> {
                if (t >= 600 || !site.edge().isWithinDistance(owner.getEntityPos(), 7)) finish(owner);
                else if (t % 20 == 0) site.outline(owner);
            }
            case BUILD -> build(owner, t);
            case RESURFACE -> {
                if (pet.visualAction()!=TetoAction.RINK_POUR || !site.center().isWithinDistance(owner.getEntityPos(),17)) { cancel(); return; }
                if (t == 22) {
                    int fixed=RinkSurface.resurface(owner,pet,site);
                    TetoDialogue.tell(owner, fixed == 0 ? "rink_water" : "rink_refreshed");
                    if (fixed > 0) pet.diary.exchange("rink_wear","diary.tetogotchi.rink_refreshed");
                }
                if (t>=35) cancel();
            }
            case SOLO, PAIR -> glide(owner, t);
            case FREE -> followSkater(owner,t);
            case COCOA -> cocoa(owner, t);
            default -> throw new IllegalStateException("Inactive winter activity");
        }
    }

    private boolean canDrink(ServerPlayerEntity owner) {
        return !pet.isDiabetic() && pet.coldAppearance()==0 && owner.squaredDistanceTo(pet)<=9
                && owner.currentScreenHandler==owner.playerScreenHandler && owner.isOnGround() && pet.isOnGround();
    }

    private static boolean cup(ItemStack stack) {
        return stack.getCount()==1 && ItemStack.areItemsAndComponentsEqual(stack,
                com.tetogotchi.registry.TetogotchiItems.HOT_CHOCOLATE.getDefaultStack());
    }

    private void inviteCocoa(ServerPlayerEntity owner) {
        if (!canDrink(owner) || owner.isUsingItem()) { TetoDialogue.tell(owner,"cocoa_later"); return; }
        if (cup(owner.getMainHandStack())) {
            for (int i=TetoInventory.BACKPACK_START;i<TetoInventory.SIZE;i++) {
                if (!cup(pet.tetoInventory().getStack(i))) continue;
                enter(Mode.COCOA,owner);
                portion=i;
                cup=owner.getMainHandStack();
                TetoDialogue.tell(owner,"cocoa_ready");
                return;
            }
        }
        TetoDialogue.tell(owner,"cocoa_need");
    }

    private void cocoa(ServerPlayerEntity owner, int t) {
        if (t>=400 || !canDrink(owner) || owner.getMainHandStack()!=cup || !cup(cup)
                || !cup(pet.tetoInventory().getStack(portion)) || owner.isUsingItem() && owner.getActiveItem()!=cup
                || sipping && (!owner.isUsingItem() || pet.visualAction()!=TetoAction.SHARE_COCOA)) {
            finish(owner);
            return;
        }
        pet.getNavigation().stop();
        pet.getLookControl().lookAt(owner,32,18);
        if (!sipping && owner.isUsingItem()) {
            sipping=true;
            pet.showWork(TetoAction.SHARE_COCOA,owner.getItemUseTimeLeft()+14,pet.tetoInventory().getStack(portion));
        }
    }

    /** Vanilla calls this only after the player's own drink completed. */
    public static void finishedCocoa(ServerPlayerEntity owner, ItemStack consumed) {
        var pet=TetoCompanionManager.loaded(owner);
        if (pet==null) return;
        var game=pet.winterGames;
        if (game.mode!=Mode.COCOA || !game.sipping || consumed!=game.cup || !game.safe(owner) || !game.canDrink(owner)
                || !inSeason() || pet.visualAction()!=TetoAction.SHARE_COCOA || !cup(pet.tetoInventory().getStack(game.portion))) return;
        int slot=game.portion, duration=pet.actionTotalTicks(), remaining=pet.actionTicks();
        game.cancel();
        pet.tetoInventory().setStack(slot,new ItemStack(Items.BOWL));
        pet.setCompanionHunger(pet.companionHunger()+6);
        pet.showWork(TetoAction.SHARE_COCOA,duration,new ItemStack(Items.BOWL));
        pet.getDataTracker().set(TetoEntity.ACTION_TICKS,remaining);
        pet.playSound(SoundEvents.ENTITY_GENERIC_DRINK.value(),.52F,1.12F);
        TetoDialogue.tell(owner,"cocoa_done");
        pet.remember("shared_cocoa");
        pet.diary.exchange("winter_play","talk.tetogotchi.cocoa_done");
    }

    private void build(ServerPlayerEntity owner, int t) {
        if (!site.edge().isWithinDistance(owner.getEntityPos(), 8) || !site.center().isWithinDistance(pet.getEntityPos(), 18)
                || !inSeason() || !construction.step(owner,pet,t)) {
            finish(owner);
            return;
        }
        if (t >= RinkBuild.DONE) {
            rink = GlobalPos.create(owner.getEntityWorld().getRegistryKey(), site.center());
            pet.getDataTracker().set(TetoEntity.RINK_DECOR,Optional.of(site.center()));
            pet.getDataTracker().set(TetoEntity.RINK_FACING,site.forward().getHorizontalQuarterTurns());
            cancel();
            TetoDialogue.tell(owner, "rink_ready");
            pet.remember("rink_built");
        }
    }

    public static boolean canThrow(net.minecraft.entity.player.PlayerEntity player) {
        return player.getMainHandStack().isEmpty() && (player.getOffHandStack().isEmpty()
                || com.tetogotchi.item.WinterWear.color(player.getOffHandStack(),true)!=null);
    }

    public static void throwSnow(TetoEntity pet, ServerPlayerEntity owner) {
        var game = pet.winterGames;
        if (game.mode != Mode.SNOW || !owner.getUuid().equals(game.participant) || !game.round.active(game.now())
                || game.now() < game.nextOwner || !canThrow(owner)
                || game.round.down(OWNER, game.now()) || !game.safe(owner)) return;
        if (game.shoot(owner, owner.getRotationVector(), .15F)) {
            owner.swingHand(Hand.MAIN_HAND, true);
            game.nextOwner = game.now()+9;
        }
    }

    private boolean shoot(LivingEntity source, Vec3d aim, float spread) {
        ServerWorld world = (ServerWorld)pet.getEntityWorld();
        var ball = new SnowballEntity(world, source, new ItemStack(Items.SNOWBALL));
        ball.addCommandTag(TAG);
        ball.setVelocity(aim.x, aim.y, aim.z, 1.36F, spread);
        if (!world.spawnEntity(ball)) return false;
        flying.add(ball.getUuid());
        if(source instanceof ServerPlayerEntity owner && !round.down(PET,now())) tactics.incoming(pet,owner,ball,now());
        world.playSound(null, source.getX(), source.getY(), source.getZ(), SoundEvents.ENTITY_SNOWBALL_THROW, SoundCategory.PLAYERS, .55F, 1.04F);
        return true;
    }

    public static boolean collision(SnowballEntity ball, HitResult hit) {
        if (!(ball.getEntityWorld() instanceof ServerWorld world) || !ball.getCommandTags().contains(TAG)) return false;
        if (hit instanceof EntityHitResult impact) {
            var from = ball.getOwner();
            var target = impact.getEntity();
            if (from instanceof TetoEntity pet && target instanceof ServerPlayerEntity owner) pet.winterGames.hit(ball, owner, OWNER);
            else if (from instanceof ServerPlayerEntity owner && target instanceof TetoEntity pet) pet.winterGames.hit(ball, owner, PET);
        }
        world.sendEntityStatus(ball, EntityStatuses.PLAY_DEATH_SOUND_OR_ADD_PROJECTILE_HIT_PARTICLES);
        ball.discard();
        return true;
    }

    private void hit(SnowballEntity ball, ServerPlayerEntity owner, int target) {
        if (mode != Mode.SNOW || !owner.getUuid().equals(participant) || !flying.remove(ball.getUuid())
                || !safe(owner) || !round.active(now())) return;
        LivingEntity struck = target == OWNER ? owner : pet;
        var p = struck.getBoundingBox().getCenter();
        owner.getEntityWorld().spawnParticles(ParticleTypes.SNOWFLAKE, p.x, p.y, p.z, 9, .2, .21, .2, .04);
        if (round.hit(target, now())) {
            if (target == OWNER) pet.getDataTracker().set(TetoEntity.OWNER_SLIP, now());
            else {
                pet.setVisualAction(TetoAction.SNOW_TUMBLE, SnowRound.FALL);
                nextThrow = now()+SnowRound.FALL+10;
            }
            struck.playSound(SoundEvents.BLOCK_SNOW_BREAK, .8F, .84F);
        }
    }

    private void snow(ServerPlayerEntity owner) {
        if (!round.active(now())) { finish(owner); return; }
        if (pet.age % 40 == 0) flying.removeIf(id -> owner.getEntityWorld().getEntity(id) == null);
        pet.getNavigation().stop();
        pet.getLookControl().lookAt(owner, 42, 30);
        tactics.observe(owner);
        if (round.down(PET, now()) || round.down(OWNER, now())) {
            pet.setVelocity(0,pet.getVelocity().y,0);
            if(pet.visualAction()!=TetoAction.SNOW_TUMBLE && pet.visualAction().isWinterActivity()) pet.clearVisualAction();
            return;
        }
        var action=pet.visualAction();
        if ((action==TetoAction.SNOW_SCOOP && pet.actionTicks()==9 || action==TetoAction.SNOW_RUN_THROW && pet.actionTicks()==8
                || action==TetoAction.SNOW_THROW && pet.actionTicks()==10) && pet.canSee(owner)) {
            shoot(pet,tactics.aim(pet,owner),.72F);
        }
        if (now() >= nextThrow && !pet.busyPose() && pet.isOnGround()) {
            nextThrow=now()+tactics.windUp(pet,owner);
        }
        tactics.move(pet,owner,now());
    }

    private static boolean onIce(LivingEntity player) {
        var world = player.getEntityWorld();
        return player.isOnGround() && SkatingTrack.ice(world.getBlockState(player.getSteppingPos()));
    }

    public static boolean wearingSkates(net.minecraft.entity.player.PlayerEntity player) {
        return player.isAlive() && !player.isSpectator() && !player.hasVehicle() && !player.isSleeping()
                && !player.isGliding() && !player.getAbilities().flying && !player.isTouchingWater()
                && player.getEquippedStack(net.minecraft.entity.EquipmentSlot.FEET).isOf(com.tetogotchi.registry.TetogotchiItems.ICE_SKATES)
                && onIce(player);
    }

    private void startFree(ServerPlayerEntity owner) {
        if (!wearingSkates(owner) || !onIce(pet) || owner.squaredDistanceTo(pet)>16) {
            TetoDialogue.tell(owner,"rink_skates");
            return;
        }
        previousLead=owner.getEntityPos();
        heading=Vec3d.fromPolar(0,owner.getYaw());
        var offset=pet.getEntityPos().subtract(previousLead);
        side=heading.z*offset.x-heading.x*offset.z<0?-1:1;
        enter(Mode.FREE,owner);
        pet.setVisualAction(TetoAction.SKATE_SOLO,32);
        TetoDialogue.tell(owner,"rink_free");
    }

    private void followSkater(ServerPlayerEntity owner,int t) {
        if (!wearingSkates(owner) || !onIce(pet) || Math.abs(owner.getY()-pet.getY())>.15) { finish(owner); return; }
        var lead=owner.getEntityPos();
        var movement=lead.subtract(previousLead).multiply(1,0,1);
        previousLead=lead;
        if (movement.horizontalLengthSquared()>.0025) heading=movement.normalize();
        var across=new Vec3d(heading.z*side,0,-heading.x*side);
        var target=lead.add(across.multiply(1.28)).subtract(heading.multiply(.58));
        var here=pet.getEntityPos();
        var delta=target.subtract(here).multiply(1,0,1);
        var v=delta.multiply(Math.min(.46,.62/Math.max(.001,delta.length())));
        if (!clearPath(pet,v) || here.add(v).squaredDistanceTo(lead)<.78) {
            var behind=lead.subtract(here).multiply(1,0,1);
            v=behind.normalize().multiply(Math.clamp(behind.length()-1.32,-.18,.54));
            if (!clearPath(pet,v)) v=Vec3d.ZERO;
        }
        if (pet.actionTicks()<=0) pet.setVisualAction(TetoAction.SKATE_SOLO,32);
        if(v.horizontalLengthSquared()<.0004) v=Vec3d.ZERO;
        push(v,t,owner);
    }

    private SkatingTrack track(ServerPlayerEntity owner, boolean pair) {
        var world=owner.getEntityWorld();
        if (!onIce(pet) || pair && (!onIce(owner) || pet.squaredDistanceTo(owner)>6.25)) return null;
        var preferred=rink!=null && rink.dimension().equals(world.getRegistryKey()) ? rink.pos() : null;
        return SkatingTrack.find(world,pet.getEntityPos(),pair ? owner.getEntityPos() : null,preferred);
    }

    private void startSkating(ServerPlayerEntity owner, Mode chosen) {
        var track=track(owner,chosen==Mode.PAIR);
        if (track==null) {
            TetoDialogue.tell(owner, "rink_step"); return;
        }
        trackCenter=track.center();
        var offset = pet.getEntityPos().subtract(trackCenter.up().toBottomCenterPos());
        angle = Math.atan2(offset.z, offset.x);
        radius = track.radius();
        direction = 1;
        if (chosen == Mode.PAIR) {
            var other = owner.getEntityPos().subtract(trackCenter.up().toBottomCenterPos());
            direction = offset.x * other.z - offset.z * other.x < 0 ? -1 : 1;
        }
        turns = 0;
        enter(chosen, owner);
        TetoDialogue.tell(owner, chosen == Mode.PAIR ? "rink_together" : "rink_alone");
    }

    private static BlockPos iceBelow(Vec3d feet) { return BlockPos.ofFloored(feet.add(0, -.08, 0)); }
    private static boolean clearPath(LivingEntity skater, Vec3d step) {
        var world = skater.getEntityWorld();
        var future = skater.getEntityPos().add(step.multiply(3));
        var floor = iceBelow(future);
        return world.isChunkLoaded(floor) && world.getWorldBorder().contains(floor) && SkatingTrack.ice(world.getBlockState(floor))
                && world.isSpaceEmpty(skater, skater.getBoundingBox().stretch(step.multiply(2)).contract(.01));
    }
    private static void velocity(ServerPlayerEntity owner, Vec3d v) {
        owner.setVelocity(v.x, owner.getVelocity().y, v.z);
        owner.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(owner));
    }
    private Vec3d step(LivingEntity skater, double lane) {
        var target = trackCenter.up().toBottomCenterPos().add(Math.cos(angle)*lane, 0, Math.sin(angle)*lane);
        var delta = target.subtract(skater.getEntityPos()).multiply(1, 0, 1);
        return delta.multiply(Math.min(.35, .225 / Math.max(.001, delta.length())));
    }
    private void glide(ServerPlayerEntity owner, int t) {
        var input = owner.getPlayerInput();
        boolean pair = mode == Mode.PAIR;
        if(pair && wearingSkates(owner) && onIce(pet) && owner.squaredDistanceTo(pet)<=10 && !input.jump() && !input.sneak()
                && (input.forward() || input.backward() || input.left() || input.right())) { startFree(owner); return; }
        if (!onIce(pet) || pair && (!onIce(owner) || input.jump() || input.sneak() || input.forward() || input.backward()
                || input.left() || input.right() || owner.squaredDistanceTo(pet) > 10) || t >= 1200) { finish(owner); return; }
        var a = step(pet, radius);
        var b = pair ? step(owner, radius + SkatingTrack.GAP) : Vec3d.ZERO;
        if (!clearPath(pet, a) || pair && !clearPath(owner, b)) { finish(owner); return; }
        if (t == 1 || pet.actionTicks() <= 0) pet.setVisualAction(pair ? TetoAction.SKATE_PAIR : TetoAction.SKATE_SOLO, 32);
        push(a,t,owner);
        if (pair) velocity(owner, b);
        angle += direction * .037 * Math.min(1, ++turns / 16.0);
    }

    private void push(Vec3d a,int t,ServerPlayerEntity owner) {
        pet.getNavigation().stop();
        pet.setVelocity(a.x, pet.getVelocity().y, a.z);
        pet.velocityDirty = true;
        if (a.horizontalLengthSquared()<.0004) return;
        float yaw = (float)Math.toDegrees(Math.atan2(-a.x, a.z));
        pet.setYaw(yaw); pet.setBodyYaw(yaw); pet.setHeadYaw(yaw);
        if (t % 4 == 0) owner.getEntityWorld().spawnParticles(ParticleTypes.SNOWFLAKE,
                pet.getX(), pet.getY()+.05, pet.getZ(), 2, .07, .02, .07, .01);
    }

    void write(WriteView out) {
        if (rink != null) {
            out.put("WinterRink", GlobalPos.CODEC, rink);
            out.putInt("WinterRinkFacing",facing(pet));
        }
    }
    void read(ReadView in) {
        cancel();
        rink = in.read("WinterRink", GlobalPos.CODEC).orElse(null);
        int direction=in.getInt("WinterRinkFacing",-1);
        boolean valid=rink!=null && direction>=0 && direction<4 && rink.dimension()==World.OVERWORLD;
        pet.getDataTracker().set(TetoEntity.RINK_FACING,valid ? direction : -1);
        pet.getDataTracker().set(TetoEntity.RINK_DECOR,valid ? Optional.of(rink.pos()) : Optional.empty());
        nextRequest = 0;
    }
}
