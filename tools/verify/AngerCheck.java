package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFollowOwnerGoal;
import com.tetogotchi.entity.ai.TetoFleeGoal;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.progression.*;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.item.Items;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;

import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageSources;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.ReloadableRegistries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.dedicated.MinecraftDedicatedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.event.GameEvent;

/** Flat, obstacle-free server fixture. Exercise real incoming damage and integrate navigation per tick. */
public final class AngerCheck {
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Server extends MinecraftDedicatedServer {
        // This fixture registers commands as INTEGRATED and has a single local owner.
        @Override public boolean isDedicated() { return false; }
        @Override public int getCurrentPlayerCount() { return 1; }
        Server() { super(null, null, null, null, null, null, null); }
        @Override public ReloadableRegistries.Lookup getReloadableRegistries() {
            return new ReloadableRegistries.Lookup(DynamicRegistryManager.EMPTY);
        }
    }

    private static final class Sources extends DamageSources {
        Sources() { super(null); }
        @Override public DamageSource mobAttack(LivingEntity attacker) {
            return new DamageSource(RegistryEntry.of(new DamageType("mob", 0.1F)), attacker);
        }
    }

    private static final class Level extends ServerWorld {
        Server server;
        Sources sources;
        boolean fire;
        @Override public BlockState getBlockState(BlockPos pos) {
            if (fire && pos.equals(BlockPos.ORIGIN.east())) return Blocks.FIRE.getDefaultState();
            return (pos.getY() < 0 ? Blocks.STONE : Blocks.AIR).getDefaultState();
        }
        @Override public boolean isChunkLoaded(int x, int z) { return true; }
        @Override public net.minecraft.world.BlockView getChunkAsView(int x, int z) { return this; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public net.minecraft.world.border.WorldBorder getWorldBorder() { return border; }
        net.minecraft.world.border.WorldBorder border;
        @Override public java.util.List<net.minecraft.util.shape.VoxelShape> getEntityCollisions(Entity e, net.minecraft.util.math.Box box) {
            return java.util.List.of();
        }
        @Override public DamageSources getDamageSources() { return sources; }
        @Override public <T extends ParticleEffect> int spawnParticles(T effect, double x, double y, double z,
                int count, double dx, double dy, double dz, double speed) { return count; }
        Level() { super(null, null, null, null, null, null, false, 0, java.util.List.of(), false, null); }
        Companion current;
        @Override public Entity getEntityById(int id) { return current != null && current.getId() == id ? current : null; }
        @Override public <T extends Entity> java.util.List<T> getEntitiesByClass(Class<T> type,
                net.minecraft.util.math.Box box, java.util.function.Predicate<? super T> filter) {
            if (type.isInstance(current) && filter.test(type.cast(current))) return java.util.List.of(type.cast(current));
            return java.util.List.of();
        }
        @Override public Server getServer() { return server; }
        @Override public long getTime() { return 0; }
        @Override public void sendEntityDamage(Entity entity, DamageSource source) { }
        @Override public void emitGameEvent(RegistryEntry<GameEvent> event, Vec3d pos, GameEvent.Emitter emitter) { }
    }

    private static final class Wire extends ServerPlayNetworkHandler {
        Wire() { super(null, null, null, null); }
        int titles, subtitles, fades;
        @Override public void sendPacket(Packet<?> packet) {
            if (packet instanceof TitleS2CPacket) titles++;
            if (packet instanceof SubtitleS2CPacket) subtitles++;
            if (packet instanceof TitleFadeS2CPacket) fades++;
        }
    }

    private static final class Owner extends ServerPlayerEntity {
        Level level;
        Owner() { super(null, null, null, null); }
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isOnFire() { return false; }
        int replies;
        float health;
        @Override public float getHealth() { return health; }
        @Override public boolean damage(ServerWorld world, DamageSource source, float amount) {
            if (amount <= 0 || amount > 1 || amount >= health || !(source.getAttacker() instanceof TetoEntity))
                throw new AssertionError("unsafe response");
            replies++;
            return true;
        }
        @Override public boolean isInCreativeMode() { return false; }
        @Override public ItemStack getWeaponStack() { return ItemStack.EMPTY; }
        int xp, swords;
        Text chat;
        ItemStack held;
        @Override public void sendMessage(Text message, boolean overlay) { if (!overlay) chat = message; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public ItemStack getStackInHand(net.minecraft.util.Hand hand) { return held; }
        @Override public void addExperience(int amount) { xp += amount; }
        @Override public boolean giveItemStack(ItemStack stack) {
            if (stack.isOf(Items.STONE_SWORD)) swords += stack.getCount();
            return true;
        }
    }

    private static final class Navigation extends MobNavigation {
        final Companion companion;
        int routes;
        Vec3d goal;
        Navigation(Companion companion) { super(companion, null); this.companion = companion; }
        @Override public boolean startMovingTo(double x, double y, double z, double speed) {
            routes++;
            goal = new Vec3d(x, y, z);
            return true;
        }
        @Override public boolean startMovingTo(Entity target, double speed) {
            return startMovingTo(target.getX(), target.getY(), target.getZ(), speed);
        }
        @Override public void stop() { goal = null; }
        @Override public boolean isIdle() { return goal == null; }
        @Override public void tick() {
            if (goal == null) return;
            Vec3d delta = goal.subtract(companion.getEntityPos());
            if (delta.length() <= 0.2) {
                companion.setPosition(goal);
                stop();
            } else companion.setPosition(companion.getEntityPos().add(delta.normalize().multiply(0.2)));
        }
    }

    private static final class Companion extends TetoEntity {
        final Owner owner;
        final Navigation nav;
        Companion(Owner owner) {
            super(EntityType.WOLF, null);
            this.owner = owner;
            setWorld(owner.level);
            nav = new Navigation(this);
            setMode(TetoMode.FOLLOW);
            setSilent(true);
        }
        @Override public LivingEntity getOwner() { return owner; }
        @Override public boolean isOwner(LivingEntity player) { return owner == player; }
        @Override public boolean buildingPen() { return false; }
        @Override public Navigation getNavigation() { return nav; }
        @Override public boolean canSee(Entity target) { return true; }
        String lastLine;
        @Override public void sayChat(String key, Object... args) { lastLine = key; }
        @Override public void syncToOwner(ServerPlayerEntity player) { }
        void advance(int ticks) {
            for (int i = 0; i < ticks; i++) {
                age++;
                tickCalled();
                tickOffendedAvoidance();
                nav.tick();
            }
        }
    }

    private static void expect(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }

    private static void quests(Owner owner) throws ReflectiveOperationException {
        var wire = allocate(Wire.class);
        owner.networkHandler = wire;
        var tree = ProgressTree.get();
        var node = tree.node("combat_stance");
        var teto = new Companion(owner);
        var data = teto.progression();
        teto.devReadyNextNode(owner);
        expect(data.isReady(node.id()) && !tree.isAvailable(data, node) && tree.isClaimable(data, node),
                "dev ready must be claimable in tree, never active");
        expect(wire.titles == 1 && wire.subtitles == 1 && wire.fades == 1, "dev title");
        teto.claimNode(owner, node.id());
        teto.claimNode(owner, node.id());
        expect(data.isCompleted(node.id()) && !tree.isAvailable(data, node) && !tree.isClaimable(data, node)
                && owner.xp == 160 && owner.swords == 1, "tree payout once");
        var old = data.toNbt();
        old.getListOrEmpty("Ready").add(net.minecraft.nbt.NbtString.of(node.id()));
        var restored = TetogotchiData.fromNbt(old);
        expect(restored.isCompleted(node.id()) && !restored.isReady(node.id()), "legacy overlap");
        var normal = new Companion(owner);
        normal.onOwnerDefeatedHostile(teto);
        normal.refreshProgressTree();
        expect(wire.titles == 2 && wire.subtitles == 2 && wire.fades == 2, "normal title once");
        normal.devCompleteNextNode(owner);
        expect(owner.xp == 320 && owner.swords == 2, "dev payout");
        data.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        for (var n : tree.nodes().values()) if (!n.id().equals(TetogotchiData.ROMANCE_WEDDING_NODE)) data.complete(n.id());
        teto.devReadyNextNode(owner);
        teto.devGrantStats(owner);
        teto.devCompleteNextNode(owner);
        expect(data.isWeddingReady() && !data.isMarried() && data.getStat(StatType.WEDDING_PLANS) == 0,
                "dev cannot sign wedding");
        System.out.println("QuestCheck: dev + normal, titles, payouts, legacy, wedding OK");
    }

    private static void chat(Owner owner, String line) {
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.CHAT_MESSAGE.invoker().onChatMessage(
                net.minecraft.network.message.SignedMessage.ofUnsigned(line), owner, null);
    }

    private static void buttons(Owner owner) throws Exception {
        TetoCompanionManager.registerEvents();
        var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.server.command.ServerCommandSource>();
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.invoker().register(dispatcher, null,
                net.minecraft.server.command.CommandManager.RegistrationEnvironment.INTEGRATED);
        var source = new net.minecraft.server.command.ServerCommandSource(net.minecraft.server.command.CommandOutput.DUMMY,
                Vec3d.ZERO, net.minecraft.util.math.Vec2f.ZERO, owner.level, net.minecraft.command.permission.PermissionPredicate.NONE,
                "Tester", Text.literal("Tester"), owner.level.server, owner);
        owner.setBoundingBox(new net.minecraft.util.math.Box(0, 0, 0, 2, 2, 2));
        owner.setUuid(java.util.UUID.randomUUID());
        for (var choice : java.util.List.of("yes", "no", "later")) {
            var teto = new Companion(owner);
            owner.level.current = teto;
            teto.progression().addUnlock(TetogotchiData.UNLOCK_ROMANCE);
            teto.progression().setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(10));
            teto.progression().setSkillXp(SkillBranch.ROMANCE, SkillBranch.ROMANCE.xpForLevel(1));
            net.fabricmc.fabric.api.message.v1.ServerMessageEvents.CHAT_MESSAGE.invoker().onChatMessage(
                    net.minecraft.network.message.SignedMessage.ofUnsigned("Teto, let's talk"), owner, null);
            var commands = new java.util.ArrayList<String>();
            owner.chat.visit((style, part) -> {
                // The clickable padding inherits the label's command. Count visible labels only.
                if (!part.isBlank() && style.getClickEvent() instanceof net.minecraft.text.ClickEvent.RunCommand click) {
                    commands.add(click.command());
                }
                return java.util.Optional.empty();
            }, net.minecraft.text.Style.EMPTY);
            expect(commands.size() == 3 && commands.stream().distinct().count() == 3, "chat prompt with 3 buttons: " + owner.chat);
            var command = commands.stream().filter(c -> c.contains(" " + choice + " ")).findFirst().orElseThrow().substring(1);
            expect(dispatcher.execute(command, source) == 1, "click " + choice);
            expect(owner.chat.toString().contains(choice.equals("later") ? "deferred" : "heart_1_" + choice), "reply " + owner.chat);
            expect(dispatcher.execute(command, source) == 0, "stale reply");
        }
        var pet = new Companion(owner);
        pet.setOwnerUuid(owner.getUuid());
        owner.level.current = pet;
        chat(owner, "Тето, остановись, пожалуйста!");
        expect(pet.mode() == TetoMode.STAY, "addressed stop");
        chat(owner, "он сказал: за мной");
        expect(pet.mode() == TetoMode.STAY, "incidental mention");
        chat(owner, "ИДЁМ!");
        expect(pet.mode() == TetoMode.FOLLOW, "resume without name");
        var stranger = allocate(Owner.class);
        stranger.level = owner.level;
        stranger.setBoundingBox(owner.getBoundingBox());
        chat(stranger, "стой");
        expect(pet.mode() == TetoMode.FOLLOW, "ignore other players");
        chat(owner, "Teto, come here!");
        expect(pet.isCalled(), "call");
        chat(owner, "подожди здесь");
        expect(!pet.isCalled() && pet.mode() == TetoMode.STAY, "stop cancels call");
        chat(owner, "за мной");
        chat(owner, "поцелуй меня");
        expect(pet.kissAskTicks == 0, "chat cannot bypass romance gate");
        chat(owner, "обними меня!");
        expect(pet.visualAction() == TetoAction.HUG, "chat hug in reach");
        var close = new Companion(owner);
        owner.level.current = close;
        close.progression().addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        close.progression().setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(10));
        close.progression().setSkillXp(SkillBranch.ROMANCE, SkillBranch.ROMANCE.xpForLevel(2));
        chat(owner, "Тето, можно поцелуй?");
        expect(close.kissAskTicks > 0, "chat starts unlocked kiss");
        owner.level.current = pet;
        System.out.println("ChatCheck: addressed, bare, strangers, incidental speech, stop, follow, call, hug, locked/unlocked kiss OK");
        pet.progression().addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        for (int i = 1; i <= 4; i++) {
            owner.held = new ItemStack(Items.COOKIE);
            pet.feedCooldown = 0;
            expect(pet.interactMob(owner, net.minecraft.util.Hand.MAIN_HAND).isAccepted() && owner.held.isEmpty(), "single cookie");
            expect(pet.isDiabetic() == (i == 4), "cookie threshold " + i);
            if (i == 1) expect("gift_cookie".equals(pet.lastLine), "first cookie line: " + pet.lastLine);
        }
        System.out.println("ButtonCheck: Fabric chat -> clickable commands -> Brigadier yes/no/later, replay, 4 cookies OK");
    }

    public static void run() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var owner = allocate(Owner.class);
        owner.health = 20;
        owner.level = allocate(Level.class);
        owner.level.border = new net.minecraft.world.border.WorldBorder();
        owner.level.sources = allocate(Sources.class);
        owner.level.server = allocate(Server.class);
        var pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(owner, new Vec3d(1, 0, 0));
        var teto = new Companion(owner);
        quests(owner);
        buttons(owner);
        owner.networkHandler = null; // The fake Brigadier wire has no Fabric play-channel addon.
        teto.commandCall(owner);
        var hit = new DamageSource(RegistryEntry.of(new DamageType("player", 0.1F)), owner);
        float before = teto.getHealth();
        expect(teto.damage(owner.level, hit, 1) && teto.getHealth() < before, "owner hit must land");
        expect(teto.isOffended() && teto.visualAction() == TetoAction.FLINCH && !teto.isCalled() && owner.replies == 0
                && "hit_player".equals(teto.lastLine), "owner hit must interrupt recall and produce immediate recoil and a reply");
        teto.commandCall(owner);
        teto.advance(9);
        expect(teto.visualAction() == TetoAction.SLAP, "no wind-up after recoil");
        teto.advance(7);
        expect(owner.replies == 0, "no damage before contact");
        teto.advance(13);
        expect(teto.distanceTo(owner) > 2 && !teto.isCalled(), "recall must not cancel retreat");
        expect(owner.replies == 1, "one weak response");
        expect(teto.nav.routes == 1 && teto.distanceTo(owner) <= 5, "one bounded retreat path");
        teto.breadWhileOffended = true;
        teto.commandApologize(owner);
        expect(!teto.isOffended() && teto.nav.isIdle(), "apology ends retreat");
        teto.commandCall(owner);
        expect(teto.isCalled(), "call allowed after apology");
        teto.setPosition(0, 0, 0);
        teto.addEmotion(0, 0, 0, 65);
        teto.advance(80);
        expect(!teto.isCalled() && teto.isOffended() && owner.replies == 2 && teto.nav.isIdle()
                && teto.nav.routes == 2 && teto.distanceTo(owner) > 3, "strong anger: one response and one retreat");
        teto.apologyCooldown = 0;
        teto.breadWhileOffended = true;
        teto.commandApologize(owner);
        expect(teto.emotionAnger() == 0 && !teto.isOffended(), "anger apology");
        teto.apologyCooldown = 0;
        teto.addEmotion(0, 0, 0, 40);
        expect(!teto.isOffended() && teto.canApologize(), "anger without offense");
        teto.breadWhileOffended = true;
        teto.commandApologize(owner);
        expect(teto.emotionAnger() == 0, "moderate anger apology");
        owner.health = 0.5F;
        teto.setPosition(0, 0, 0);
        teto.addEmotion(0, 0, 0, 80);
        teto.advance(25);
        expect(owner.replies == 2 && teto.distanceTo(owner) > 3, "fragile player: retreat without damage");
        owner.health = 20;
        var distant = new Companion(owner);
        distant.setPosition(6, 0, 0);
        distant.breadWhileOffended = true;
        distant.addEmotion(0, 0, 0, 80);
        distant.advance(5);
        expect(owner.replies == 2 && !distant.breadWhileOffended, "new dispute clears stale bread, no remote slap");
        distant.setPosition(0, 0, 0);
        distant.advance(25);
        expect(owner.replies == 3 && distant.distanceTo(owner) > 3, "one delayed slap on approach and retreat");
        pos.set(owner, new Vec3d(36, 0, 0));
        for (boolean calling : new boolean[]{true, false}) {
            var walker = new Companion(owner);
            walker.setOnGround(true);
            var follow = new TetoFollowOwnerGoal(walker, 1.1, 8, 4.5F, false);
            if (calling) walker.commandCall(owner);
            else {
                expect(follow.canStart(), "follow begins");
                follow.start();
            }
            for (int i = 0; i < 120; i++) {
                walker.age++;
                if (calling) walker.tickCalled(); else follow.tick();
                walker.tickSmartMovement();
                if (i % 10 == 0) walker.maintainProximity(owner);
                expect(walker.getX() == 0 && walker.getVelocity().y == 0, "no flat-ground recovery or hop");
            }
            for (int i = 0; i < 200 && walker.squaredDistanceTo(owner) > (calling ? 4 : 20.25); i++) {
                double previous = walker.getX();
                walker.age++;
                if (calling) walker.tickCalled(); else follow.tick();
                walker.nav.tick();
                walker.tickSmartMovement();
                if (i % 10 == 0) walker.maintainProximity(owner);
                expect(walker.getX() > previous && walker.getX() - previous <= 0.201, "continuous approach");
            }
            if (calling) walker.tickCalled(); else follow.stop();
            expect(!walker.isCalled() && walker.nav.isIdle() && walker.squaredDistanceTo(owner) <= (calling ? 4 : 20.25),
                    "arrived: call=" + calling + " pos=" + walker.getEntityPos() + " remaining=" + walker.calledTicks);
        }
        var runner = new Companion(owner);
        runner.nearestThreat = new net.minecraft.entity.mob.CreeperEntity(EntityType.CREEPER, null);
        runner.nearestThreat.setPosition(2, 0, 0);
        runner.frightened = true;
        var flee = new TetoFleeGoal(runner, 1.45);
        flee.start();
        for (int i = 0; i < 15; i++) { flee.tick(); runner.nav.tick(); }
        expect(runner.getX() < -2.5, "creeper retreat increases separation");
        flee.stop();
        runner = new Companion(owner);
        owner.level.fire = true;
        runner.setOnGround(true);
        runner.setFireTicks(90);
        var escape = new TetoFluidEscapeGoal(runner);
        escape.start();
        for (int i = 0; i < 15; i++) { escape.tick(); runner.nav.tick(); }
        expect("fire_fear".equals(runner.lastLine) && runner.getX() < -2.5, "fire warning and actual retreat");
        System.out.println("Movement: 120 stalled ticks, smooth call and follow from 36, creeper and fire retreat passed");
        System.out.println("AngerCheck: hit, anger, retreat, fragile player and apologies passed");
    }
}
