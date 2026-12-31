package com.tetogotchi.entity;

import com.tetogotchi.network.RhythmPayload;
import com.tetogotchi.registry.TetoRecords;
import net.minecraft.block.entity.JukeboxBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;

import java.util.Locale;
import java.util.Set;

/** The server owns turn order, timings, rewards and validation of the playing disc. */
final class TetoPastimes {
    private enum Activity {
        NONE(0), MIRROR(1), DUET(2), DANCE(4), RHYTHM(8);
        final int bit;
        Activity(int bit) { this.bit = bit; }
    }
    private static final int ALL = 15;
    private long gameDay = Long.MIN_VALUE;
    private int played, farewell;
    private static final Set<String> EERIE = Set.of("music_disc_5", "music_disc_11", "music_disc_13");
    private final TetoEntity teto;
    private Activity current = Activity.NONE;
    private int round, start, deadline, choiceId, nextStart, nextReward, nextScan;
    private boolean crouch, ready, stepped;
    private BlockPos listening;
    private long playbackStart;
    private String playing = "";
    private int tempo = 120;
    private final TetoPairDance dance;

    TetoPastimes(TetoEntity teto) { this.teto = teto; dance = new TetoPairDance(teto); }
    boolean busy() { return current != Activity.NONE || dance.busy(); }
    boolean danceReply(ServerPlayerEntity owner, int id, String choice) { return dance.reply(owner,id,choice); }
    boolean finishingDay() { return farewell > 0; }

    private void rollDay() {
        long day = Math.floorDiv(teto.getEntityWorld().getTimeOfDay(), TetoEntity.DAY_TICKS);
        if (gameDay == day) return;
        gameDay = day;
        played = 0;
    }

    void write(WriteView view) {
        dance.write(view);
        view.putLong("GameDay", gameDay);
        view.putInt("DailyGames", played);
        view.putInt("GamesFarewell", farewell);
    }

    void read(ReadView view) {
        dance.read(view);
        gameDay = view.getLong("GameDay", Long.MIN_VALUE);
        int mask = view.getInt("DailyGames", 0);
        played = mask >= 0 && mask <= ALL ? mask : 0;
        farewell = Math.clamp(view.getInt("GamesFarewell", 0), 0, 228);
    }

    private void say(ServerPlayerEntity owner, String intent, String key) {
        TetoDialogue.tell(owner, key);
        teto.diary.exchange(intent, "talk.tetogotchi." + key);
        teto.chatCooldown = Math.max(teto.chatCooldown, 140);
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if ((finishingDay() || teto.visualAction().isFinalKiss()) && teto.isOwner(owner)
                && switch (text) {
                    case "нет", "не надо", "не целуй", "без поцелуя", "стоп", "стоп игра", "хватит", "no", "stop", "stop game", "no kiss", "don't kiss me" -> true;
                    default -> false;
                }) {
            cancel();
            say(owner, "game_stop", "play_stop");
            return true;
        }
        if (dance.chat(owner,text)) return true;
        if (text.equals("парный танец") || text.equals("потанцуем вдвоем") || text.equals("couple dance")) {
            if (!busy() && !finishingDay() && teto.sharedSafe(owner)) dance.invite(owner,nearby(owner),true);
            return true;
        }
        switch (text) {
            case "поиграем", "играть", "повтори за мной", "сыграем", "игра", "play", "copy me" -> start(owner, Activity.MIRROR);
            case "споем", "спой", "петь", "споем вместе", "спой со мной", "дуэт", "sing", "sing together" -> start(owner, Activity.DUET);
            case "потанцуем", "танцуй", "танцевать", "станцуй", "потанцуй со мной", "dance", "dance together" -> startDance(owner);
            case "ритм", "баттл", "ритм баттл", "ритм-баттл", "битва", "поединок", "fnf", "rhythm", "battle" -> start(owner, Activity.RHYTHM);
            case "ла", "ла ла", "ла-ла", "la", "la la" -> { return reply(owner, choiceId, "duet_la"); }
            case "на", "на на", "на-на", "na", "na na" -> { return reply(owner, choiceId, "duet_na"); }
            case "хватит", "закончим", "стоп игра", "stop game" -> {
                if (!busy()) return false;
                cancel();
                say(owner, "game_stop", "play_stop");
            }
            default -> { return false; }
        }
        return true;
    }

    private JukeboxBlockEntity nearby(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        BlockPos origin=teto.getBlockPos();
        JukeboxBlockEntity nearest=null;
        double best=Double.MAX_VALUE;
        // Query block entities in up to four already-loaded chunks instead of scanning 1,575 blocks.
        for (int cx=(origin.getX()-7)>>4; cx<=(origin.getX()+7)>>4; cx++) {
            for (int cz=(origin.getZ()-7)>>4; cz<=(origin.getZ()+7)>>4; cz++) {
                var chunk=world.getChunkManager().getWorldChunk(cx,cz);
                if (chunk==null) continue;
                for (var entry:chunk.getBlockEntities().values()) {
                    if (!(entry instanceof JukeboxBlockEntity box) || box.isRemoved() || !box.getManager().isPlaying()
                            || box.getManager().getSong()==null) continue;
                    var p=box.getPos();
                    if (Math.abs(p.getX()-origin.getX())>7 || Math.abs(p.getZ()-origin.getZ())>7
                            || Math.abs(p.getY()-origin.getY())>3 || !p.isWithinDistance(owner.getEntityPos(),10)) continue;
                    double distance=p.getSquaredDistance(origin);
                    if (distance<best) { nearest=box; best=distance; }
                }
            }
        }
        return nearest;
    }

    static String reaction(ItemStack disc, String description) {
        if (EERIE.contains(Registries.ITEM.getId(disc.getItem()).getPath())) return "disc_eerie";
        String name = (disc.getName().getString() + " " + description).toLowerCase(Locale.ROOT);
        return name.contains("teto") || name.contains("тето") || name.contains("テト") || name.contains("てと")
                ? "disc_self" : "disc_nice";
    }

    private String observe(ServerPlayerEntity owner, JukeboxBlockEntity box, boolean automatic) {
        if (box == null) { playing = ""; listening = null; tempo = 120; return ""; }
        var disc = box.getStack();
        var track = TetoRecords.track(disc);
        var manager = box.getManager();
        long began = owner.getEntityWorld().getTime() - manager.getTicksSinceSongStarted();
        String id = Registries.ITEM.getId(disc.getItem()).toString();
        String key = reaction(disc, track != null ? track.title() : manager.getSong().description().getString());
        if (!box.getPos().equals(listening) || !playing.equals(id) || Math.abs(playbackStart - began) > 2) {
            listening = box.getPos();
            playing = id;
            playbackStart = began;
            tempo = track == null ? 120 : track.bpm();
            boolean spooky = key.equals("disc_eerie");
            teto.addEmotion(spooky ? -3 : 3, spooky ? 3 : 0, 0, 0);
            if (automatic && !spooky && !finishingDay()) dance.invite(owner,box,false);
            if (!dance.busy()) {
                TetoDialogue.tell(owner, key);
                teto.diary.exchange("record", "talk.tetogotchi." + key, disc.getItem());
            }
            teto.dialogue.pause();
            teto.attention.listened();
            teto.newYear.listened(owner, disc.getItem(), began);
            if (!busy()) teto.setVisualAction(spooky ? TetoAction.BOO : key.equals("disc_self")
                    ? TetoAction.RECOGNIZE : TetoAction.LISTEN, 32);
        } else if (automatic && !finishingDay() && teto.progression.isMarried() && teto.newYear.danceInvitation(owner)) {
            // A disc already playing during the greeting can still accompany the invitation.
            dance.invite(owner, box, false);
        }
        return key;
    }

    void startDance(ServerPlayerEntity owner) { start(owner, Activity.DANCE); }

    private void start(ServerPlayerEntity owner, Activity activity) {
        if (busy() || finishingDay() || teto.age < nextStart || !teto.sharedSafe(owner) || !teto.canSee(owner)) return;
        nextStart = teto.age + 25;
        if (teto.isBusyWithAction() || teto.visualAction().isWork() || teto.dialogue.occupied() || teto.squaredDistanceTo(owner) > 64) {
            TetoDialogue.tell(owner, "play_busy");
            return;
        }
        if (teto.isTired() || teto.isWeakFromHunger() || teto.fatigue >= 85) {
            say(owner, "play", "play_tired");
            teto.setVisualAction(TetoAction.CONCERN, 30);
            return;
        }
        if (activity == Activity.RHYTHM || activity == Activity.DANCE) {
            var box = nearby(owner);
            if (observe(owner, box,false).equals("disc_eerie")) { say(owner, "play", "play_eerie"); return; }
            if (activity == Activity.RHYTHM) {
                if (box == null) { say(owner, "rhythm", "play_need_disc"); return; }
                var track = TetoRecords.track(box.getStack());
                var manager = box.getManager();
                if (!RhythmPayload.start(owner, teto, tempo, track == null ? 0 : track.offset(),
                        manager.getTicksSinceSongStarted(), manager.getSong().getLengthInTicks())) {
                    say(owner, "rhythm", "play_rewind");
                    return;
                }
            }
        }
        current = activity;
        round = choiceId = 0;
        ready = stepped = false;
        teto.getNavigation().stop();
        if (current == Activity.MIRROR || current == Activity.DUET) cue(owner);
        else {
            start = teto.age;
            deadline = start + Math.round(19200F / tempo);
            say(owner, current == Activity.DANCE ? "dance" : "rhythm", current == Activity.DANCE ? "play_dance" : "play_rhythm");
            if (current == Activity.RHYTHM) teto.setVisualAction(TetoAction.RHYTHM_READY, 32);
            else teto.setVisualAction(TetoAction.DANCE, deadline - start);
        }
    }

    private int period() { return Math.round(1200F / tempo); }

    private void cue(ServerPlayerEntity owner) {
        start = teto.age;
        deadline = start + (current == Activity.DUET ? 190 : 110);
        crouch = teto.getRandom().nextBoolean();
        ready = false;
        choiceId = 0;
        if (current == Activity.MIRROR) {
            teto.setVisualAction(crouch ? TetoAction.CROUCH : TetoAction.HOP, 22);
            say(owner, "mirror", crouch ? "play_crouch" : "play_hop");
        } else {
            teto.setVisualAction(crouch ? TetoAction.SING : TetoAction.SING_LOW, 26);
            say(owner, "sing", crouch ? "play_la" : "play_na");
        }
    }

    private void note(boolean high, boolean voice) {
        teto.playSound((voice ? SoundEvents.BLOCK_NOTE_BLOCK_FLUTE : SoundEvents.BLOCK_NOTE_BLOCK_HARP).value(),
                0.6F, high ? 1.26F : 0.94F);
        if (teto.getEntityWorld() instanceof ServerWorld world) world.spawnParticles(ParticleTypes.NOTE,
                teto.getX(), teto.getY() + 1.78, teto.getZ(), 0, high ? 0.7 : 0.19, 0, 0, 1);
    }

    boolean reply(ServerPlayerEntity owner, int id, String answer) {
        if (current != Activity.DUET || choiceId == 0 || id != choiceId || !teto.sharedSafe(owner) || !teto.canSee(owner)
                || !("duet_la".equals(answer) || "duet_na".equals(answer))) return false;
        choiceId = 0;
        boolean high = "duet_la".equals(answer);
        note(high, false);
        advance(owner, high == crouch, answer);
        return true;
    }

    private void advance(ServerPlayerEntity owner, boolean correct, String intent) {
        if (!correct || ++round == 3) finish(owner, correct, intent, correct ? "play_win" : "play_miss");
        else {
            say(owner, intent, "play_next");
            cue(owner);
        }
    }

    private void finish(ServerPlayerEntity owner, boolean won, String intent, String line) {
        rollDay();
        if (!intent.equals("no_reply") && (current != Activity.DANCE || stepped) && played != ALL) {
            played |= current.bit;
            if (played == ALL) farewell = 228;
        }
        TetoAction result = switch (current) {
            case MIRROR -> won ? TetoAction.MIRROR_WIN : TetoAction.MIRROR_MISS;
            case DUET -> won ? TetoAction.DUET_FINISH : TetoAction.DUET_MISS;
            case DANCE -> won ? TetoAction.DANCE_BOW : TetoAction.DANCE_SOLO;
            case RHYTHM -> won ? TetoAction.RHYTHM_WIN : TetoAction.RHYTHM_LOSS;
            case NONE -> throw new IllegalStateException("No active game");
        };
        if (current == Activity.DANCE && won && stepped && !teto.surprise.danced(owner)) teto.newYear.danced(owner, false);
        teto.attention.played();
        current = Activity.NONE;
        nextStart = teto.age + 60;
        if (won && teto.age >= nextReward) {
            teto.addEmotion(10, -5, -2, -1);
            teto.noteAffection();
            teto.care.affection();
            nextReward = teto.age + 1200;
        } else if (!won) teto.addEmotion(-2, 3, 0, 0);
        teto.fatigue = Math.min(100, teto.fatigue + 4);
        teto.setVisualAction(result, 28);
        say(owner, intent, line);
    }

    void result(ServerPlayerEntity owner, boolean won, int hits, int total) {
        if (current != Activity.RHYTHM || !teto.sharedSafe(owner) || hits < 0 || total <= 0 || hits > total) return;
        finish(owner, won, "rhythm", won ? "rhythm_win" : "rhythm_loss");
    }

    void tick(ServerPlayerEntity owner) {
        rollDay();
        if (dance.busy()) { dance.tick(owner); return; }
        if (finishingDay()) { tickFarewell(owner); return; }
        if (!busy()) {
            if (teto.age >= nextScan) {
                nextScan = teto.age + 30;
                if (teto.sharedSafe(owner) && !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.dialogue.occupied())
                    observe(owner, nearby(owner),true);
            }
            return;
        }
        if (!teto.sharedSafe(owner) || !teto.canSee(owner) || teto.squaredDistanceTo(owner) > 64) { cancel(); return; }
        int elapsed = teto.age - start;
        teto.getLookControl().lookAt(owner, 40, 30);
        if (current == Activity.RHYTHM || current == Activity.DANCE) {
            if (current == Activity.RHYTHM && !RhythmPayload.playing(teto)) { cancel(); return; }
            if (listening != null && !(owner.getEntityWorld().getBlockEntity(listening) instanceof JukeboxBlockEntity box
                    && box.getManager().isPlaying() && playing.equals(Registries.ITEM.getId(box.getStack().getItem()).toString())
                    && Math.abs(owner.getEntityWorld().getTime() - box.getManager().getTicksSinceSongStarted() - playbackStart) <= 2)) {
                cancel(); say(owner, "game_stop", "play_stop"); return;
            }
            if (current == Activity.RHYTHM) return;
            if (listening == null && elapsed % period() == 0) note(elapsed / period() % 2 == 0, false);
            boolean moving = owner.isSneaking() || !owner.isOnGround();
            if (!moving) ready = true;
            if (ready && moving) stepped = true;
            if (teto.age >= deadline)
                finish(owner, stepped, "dance", stepped ? "dance_pair" : "dance_alone");
            return;
        }
        if (teto.age >= deadline) { finish(owner, false, "no_reply", "play_timeout"); return; }
        if (current == Activity.MIRROR) {
            if (elapsed == 22) teto.setVisualAction(TetoAction.MIRROR_WAIT, 42);
            if (!owner.isSneaking() && owner.isOnGround()) ready = true;
            if (ready && elapsed > 3 && (owner.isSneaking() || !owner.isOnGround() && owner.getVelocity().y > 0.05)) {
                advance(owner, crouch == owner.isSneaking(), owner.isSneaking() ? "crouch" : "jump");
            }
        } else if (current == Activity.DUET) {
            if (elapsed == 4 || elapsed == 13 || elapsed == 22) note(crouch, true);
            if (elapsed == 26) {
                teto.setVisualAction(TetoAction.DUET_LISTEN, 42);
                choiceId = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
                owner.sendMessage(TetoDialogue.line("play_turn").append(TetoDialogue.button(choiceId, "duet_la", teto.getId()))
                        .append(TetoDialogue.button(choiceId, "duet_na", teto.getId())), false);
            }
        }
    }

    private void tickFarewell(ServerPlayerEntity owner) {
        boolean safe = teto.sharedSafe(owner) && !owner.isOnFire() && !teto.isOnFire()
                && owner.hurtTime == 0 && teto.hurtTime == 0 && !teto.kitchen.busy();
        if (!safe) {
            if (teto.visualAction() == TetoAction.GAMES_YAWN) teto.clearVisualAction();
            endDay();
            return;
        }
        if (--farewell > 200) return;
        if (farewell == 200) {
            teto.setVisualAction(TetoAction.GAMES_YAWN, 32);
            if (teto.mode() == TetoMode.STAY && teto.squaredDistanceTo(owner) > 3.24 && teto.dialogue.canKiss())
                say(owner, "games_day", "games_closer");
            return;
        }
        if (farewell == 0) { endDay(); return; }
        if (teto.busyPose() || teto.dialogue.occupied()) return;
        teto.getLookControl().lookAt(owner, 40, 30);
        if (!teto.dialogue.canKiss()) {
            say(owner, "games_day", "games_sleep");
            endDay();
        } else if (teto.romance.afterGames(owner)) {
            endDay();
        } else if (teto.mode() != TetoMode.STAY && farewell % 10 == 0 && teto.squaredDistanceTo(owner) > 3.24) {
            teto.getNavigation().startMovingTo(owner, 1.0);
        }
    }

    void farewellContact(ServerPlayerEntity owner, TetoAction action) {
        if (action == TetoAction.DANCE_KISS) say(owner, "dance", "pair_dance_kiss");
        else say(owner, "games_day", "games_kiss");
    }

    private void endDay() {
        farewell = 0;
        teto.fatigue = Math.max(96, teto.fatigue);
        if (!teto.isFrightened() && !teto.isEscapingFluid() && teto.getTarget() == null) teto.getNavigation().stop();
    }

    void cancel() {
        dance.cancel();
        if (teto.visualAction().isFinalKiss() || finishingDay() && teto.visualAction() == TetoAction.GAMES_YAWN)
            teto.clearVisualAction();
        if (finishingDay()) endDay();
        if (!busy()) return;
        boolean battle = current == Activity.RHYTHM;
        current = Activity.NONE;
        if (battle) RhythmPayload.cancel(teto);
        switch (teto.visualAction()) {
            case DANCE, HOP, CROUCH, SING, SING_LOW, DUET_LISTEN, MIRROR_WAIT,
                    RHYTHM_READY, BEAT_LEFT, BEAT_DOWN, BEAT_UP, BEAT_RIGHT, RHYTHM_CLAP -> teto.clearVisualAction();
            default -> { }
        }
        choiceId = 0;
        nextStart = teto.age + 20;
    }
}
