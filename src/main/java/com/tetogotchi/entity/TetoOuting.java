package com.tetogotchi.entity;

import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/** One invitation at a time. A postponed plan holds neither items nor a destination. */
final class TetoOuting {
    private enum Plan { NONE, FISH, WALK }
    enum Question { NONE, FISH, WALK, SECOND, SHARE, RACE, DINNER, PEACE }

    private final TetoEntity teto;
    private final TetoFishing fishing;
    private final TetoPicnic picnic;
    private Plan plan = Plan.NONE, later = Plan.NONE;
    private Question question = Question.NONE;
    private int token, timeLeft, delay = 4800, recall;

    TetoOuting(TetoEntity teto) {
        this.teto = teto;
        fishing = new TetoFishing(teto, this);
        picnic = new TetoPicnic(teto, this);
    }

    boolean busy() { return plan != Plan.NONE; }

    static boolean danger(ServerWorld world, BlockPos pos) {
        return !world.getEntitiesByClass(HostileEntity.class, new Box(pos).expand(8, 5, 8),
                mob -> mob.isAlive() && !mob.isSpectator()).isEmpty();
    }

    boolean dangerNow(ServerPlayerEntity owner) {
        return danger(owner.getEntityWorld(), teto.getBlockPos()) || danger(owner.getEntityWorld(), owner.getBlockPos());
    }

    private boolean available(ServerPlayerEntity owner, Plan type) {
        ServerWorld world = owner.getEntityWorld();
        if (world.getRegistryKey() != World.OVERWORLD || world.isThundering() || !teto.isOwner(owner)
                || !owner.isAlive() || owner.isSpectator() || owner.isSleeping() || owner.hasVehicle()
                || !teto.isAlive() || teto.getEntityWorld() != world || teto.isOnFire() || owner.isOnFire()
                || owner.isInLava() || teto.isInFluid() || teto.isFrightened() || teto.isEscapingFluid()
                || teto.isTired() || teto.isWeakFromHunger() || teto.nearbyHostiles() > 0 || teto.getTarget() != null
                || teto.isLeaving() || teto.solitude.active() || teto.isOffended() || teto.isCalled()
                || teto.isSleeping() || teto.isResting() || teto.isHeadingToBed() || teto.hasPassengers()
                || teto.hasVehicle() || teto.pastimes.busy() || teto.pastimes.finishingDay() || teto.longKiss.busy()
                || teto.kitchen.busy() || teto.kitchen.waiting() || teto.journey.celebrating() || teto.journey.pending()
                || teto.life.dating() || teto.romance.celebrating() || teto.outfit.busy() || teto.guard.busy()) return false;
        if (type == Plan.WALK && (!teto.dialogue.canKiss() || teto.mode() == TetoMode.STAY
                || !world.isDay() || world.isRaining())) return false;
        // sharedSafe includes a ten-block leash. During a walk she must wait for a straggler.
        if (type == Plan.WALK && picnic.leading() && teto.squaredDistanceTo(owner) > 100) return true;
        return teto.sharedSafe(owner);
    }

    private boolean free(ServerPlayerEntity owner, Plan type) {
        return !busy() && !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.dialogue.occupied()
                && available(owner, type) && teto.canSee(owner) && !dangerNow(owner);
    }

    void tick(ServerPlayerEntity owner) {
        if (recall > 0) recall--;
        if (!busy()) {
            if (delay > 0) { delay--; return; }
            if (teto.age % 80 != 0 || teto.dialogue.busy()) return;
            delay = 1200;
            Plan first = later;
            if (first == Plan.NONE) {
                int chance = teto.personality.prefers("fishing") ? 80 : teto.personality.prefers("adventure") ? 20 : 50;
                first = teto.getRandom().nextInt(100) < chance ? Plan.FISH : Plan.WALK;
            }
            if (!propose(owner, first) && later == Plan.NONE) propose(owner, first == Plan.WALK ? Plan.FISH : Plan.WALK);
            return;
        }
        if (!available(owner, plan) || teto.age % 10 == 0 && dangerNow(owner)) {
            postpone(owner, "unsafe");
            return;
        }
        if (question == Question.PEACE && (!teto.solitude.promisedPeace() || !teto.dialogue.canKiss())) clearPrompt();
        if (question != Question.NONE) {
            if (--timeLeft <= 0) {
                if (question == Question.PEACE) clearPrompt();
                else if (question == Question.DINNER) finish(owner, "packed");
                else postpone(owner, "later_ok");
                return;
            }
            if (token == 0) prompt(owner); // rebind buttons to the current entity after loading
            if (question != Question.PEACE) return;
        }
        if (plan == Plan.WALK) picnic.tick(owner);
        else fishing.tick(owner);
    }

    private boolean propose(ServerPlayerEntity owner, Plan type) {
        if (!free(owner, type)) return false;
        if (type == Plan.FISH ? !fishing.possible(owner) : !TetoPicnic.supplied(teto)) return false;
        if (later == type) say(owner, "remember");
        invite(owner, type);
        return true;
    }

    private void invite(ServerPlayerEntity owner, Plan type) {
        plan = type;
        if (later == type) later = Plan.NONE;
        teto.getNavigation().stop();
        teto.getLookControl().lookAt(owner, 30, 20);
        teto.setVisualAction(type == Plan.FISH ? TetoAction.WAVE : TetoAction.LEAD_WAVE, 32);
        ask(owner, type == Plan.WALK ? Question.WALK : Question.FISH);
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (!teto.isOwner(owner) || owner.getEntityWorld() != teto.getEntityWorld()) return false;
        String line = text.replaceFirst("[.!?]+$", "").strip();
        if (question != Question.NONE && token != 0) {
            String choice = switch (line) {
                case "да", "давай", "ага", "ок", "yes", "ok" -> "outing_yes";
                case "нет", "не хочу", "no" -> "outing_no";
                case "потом", "позже", "later" -> "outing_later";
                default -> "";
            };
            if (!choice.isEmpty()) return reply(owner, token, choice);
        }
        Plan requested;
        switch (line) {
            case "рыбалка", "на рыбалку", "пойдем на рыбалку", "давай порыбачим", "порыбачим", "ловить рыбу",
                    "fishing", "go fishing", "let's go fishing", "fish together" -> requested = Plan.FISH;
            case "секретное свидание", "тайное свидание", "секретная прогулка", "сюрприз", "пикник", "на пикник",
                    "пойдем на пикник", "secret date", "secret walk", "surprise me", "picnic" -> requested = Plan.WALK;
            case "где ты", "тето где ты", "тето, где ты", "где встретимся", "where are you", "teto where are you",
                    "teto, where are you", "where do we meet" -> {
                if (plan != Plan.WALK) return false;
                if (recall == 0) {
                    recall = 40;
                    picnic.meet(owner);
                }
                return true;
            }
            case "закончим", "хватит", "отмена", "стоп рыбалка", "конец рыбалки", "отмени прогулку", "stop fishing",
                    "stop picnic", "cancel outing", "let's stop" -> {
                if (!busy() && later == Plan.NONE) return false;
                later = Plan.NONE;
                finish(owner, "stop");
                return true;
            }
            case "тяни", "подсекай", "клюет", "reel in", "pull", "bite" -> {
                return plan == Plan.FISH && fishing.hint(owner);
            }
            default -> { return false; }
        }
        if (recall > 0) return true;
        recall = 30;
        if (busy()) {
            if (question != Question.NONE) prompt(owner);
            else say(owner, plan == Plan.WALK ? "follow" : "watch");
        } else if (requested == Plan.WALK && !teto.dialogue.canKiss()) say(owner, "locked");
        else if (!free(owner, requested)) say(owner, "unavailable");
        else if (requested == Plan.WALK && !TetoPicnic.supplied(teto)) say(owner, "basket");
        else if (requested == Plan.FISH) {
            plan = Plan.FISH;
            if (later == plan) later = Plan.NONE;
            fishing.begin(owner);
        } else invite(owner, requested);
        return true;
    }

    void ask(ServerPlayerEntity owner, Question next) {
        question = next;
        timeLeft = 600;
        prompt(owner);
    }

    private void prompt(ServerPlayerEntity owner) {
        token = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        var line = TetoDialogue.line("outing_ask_" + question.name().toLowerCase(java.util.Locale.ROOT));
        line.append(TetoDialogue.button(token, "outing_yes", teto.getId()));
        if (question != Question.DINNER && question != Question.PEACE)
            line.append(TetoDialogue.button(token, "outing_later", teto.getId()));
        owner.sendMessage(line.append(TetoDialogue.button(token, "outing_no", teto.getId())), false);
        teto.chatCooldown = Math.max(teto.chatCooldown, 140);
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice) {
        if (question == Question.NONE || token == 0 || id != token || timeLeft <= 0 || !teto.isOwner(owner)
                || !available(owner, plan) || teto.squaredDistanceTo(owner) > 100 || !teto.canSee(owner)
                || dangerNow(owner) || question == Question.PEACE && !teto.solitude.promisedPeace()) return false;
        if (choice.equals("outing_later")) {
            if (question == Question.DINNER || question == Question.PEACE) return false;
            postpone(owner, "later_ok");
            return true;
        }
        boolean yes = choice.equals("outing_yes");
        if (!yes && !choice.equals("outing_no")) return false;
        Question answered = question;
        clearPrompt();
        switch (answered) {
            case WALK, FISH -> {
                if (!yes) finish(owner, "stop");
                else if (answered == Question.WALK) picnic.begin(owner);
                else fishing.begin(owner);
            }
            case PEACE -> {
                String key = yes ? "relief" : "honest";
                say(owner, key);
                teto.diary.exchange("outing_peace", "talk.tetogotchi.outing_" + key);
            }
            default -> fishing.answer(owner, answered, yes);
        }
        return true;
    }

    void clearPrompt() {
        question = Question.NONE;
        token = timeLeft = 0;
    }

    void say(ServerPlayerEntity owner, String key, Object... args) {
        owner.sendMessage(Text.translatable("chat.tetogotchi.format", Text.translatable("talk.tetogotchi.outing_" + key, args))
                .formatted(Formatting.LIGHT_PURPLE), false);
        teto.chatCooldown = Math.max(teto.chatCooldown, 140);
    }

    void postpone(ServerPlayerEntity owner, String reason) {
        Plan retry = picnic.served() || fishing.completed() ? Plan.NONE : plan;
        finish(owner, reason);
        if (retry != Plan.NONE) {
            later = retry;
            delay = 2400;
        }
    }

    void finish(ServerPlayerEntity owner, String line) {
        if (teto.isOwner(owner) && owner.isAlive()) say(owner, line);
        cancel();
        teto.dialogue.pause();
    }

    void cancel() {
        if (busy()) {
            fishing.reset();
            picnic.reset();
            plan = Plan.NONE;
        }
        clearPrompt();
        later = Plan.NONE;
        delay = 9600;
    }

    void write(WriteView out) {
        out.putString("OutingPlan", plan.name());
        out.putString("OutingLater", later.name());
        out.putInt("OutingDelay", delay);
        if (question != Question.NONE) {
            out.putString("OutingQuestion", question.name());
            out.putInt("OutingLeft", timeLeft);
        }
        fishing.write(out);
        if (plan == Plan.WALK) picnic.write(out);
    }

    static <E extends Enum<E>> E readEnum(ReadView in, String key, E fallback) {
        String name = in.getString(key, "");
        for (E value : fallback.getDeclaringClass().getEnumConstants()) if (name.equals(value.name())) return value;
        return fallback;
    }

    void read(ReadView in) {
        cancel();
        plan = readEnum(in, "OutingPlan", Plan.NONE);
        later = readEnum(in, "OutingLater", Plan.NONE);
        delay = Math.clamp(in.getInt("OutingDelay", 4800), 0, 9600);
        question = readEnum(in, "OutingQuestion", Question.NONE);
        timeLeft = Math.clamp(in.getInt("OutingLeft", 0), 0, 600);
        boolean fish = plan == Plan.FISH;
        fishing.read(in, fish);
        if (plan == Plan.WALK) picnic.read(in);
        if (question != Question.NONE && (timeLeft == 0 || !busy() || fish == (question == Question.WALK))) cancel();
    }
}
