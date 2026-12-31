package com.tetogotchi.entity;

import com.tetogotchi.BirthdayConfig;
import com.tetogotchi.WinterCalendar;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Vec3d;

import java.util.EnumMap;

/** Household plans use calendar days; absences and conversation limits use elapsed game ticks. */
final class TetoRoutine {
    private enum Event {
        BREAKFAST, WELCOME, ASK, GIFT, PLANT, REST, CARE, THANKS, AFTERNOON, EVENING,
        ANNIVERSARY, PICNIC, INVITE, DELAY, RAIN, GAMES, NIGHT, NOTE, HOME_DAY
    }
    private enum Question { BREAKFAST, POT, TOMORROW, PICNIC, HOME_DAY, SKETCH, EVENING }
    private static final String TALK = "talk.tetogotchi.home_";
    private static final String DIARY = "diary.tetogotchi.home_";
    private static final long NONE = -1;
    private static final int OUTING = 2400;
    private final TetoEntity teto;
    private final TetoHouse house;
    private final HomeHabits habits = new HomeHabits();
    private HomeEvening evening;
    private final EnumMap<Event, Long> days = new EnumMap<>(Event.class);
    private GlobalPos address, corner;
    private Item gift, planted, menu, keepsake;
    private long wedding = NONE, awaySince = NONE, returnUntil, followUp, next, nextChat;
    private long idea = NONE, prepared = NONE, nextDream, later, requested = NONE;
    private boolean agreed, showPot, late;
    private long homeDay = NONE;
    private boolean leftHome;
    private int sketchPractice, sketchFinish, fishPreference;
    private boolean sawFish, drewFish;
    void sawCatch() { sawFish=true; }
    private long lastSketch = NONE;

    private void sketch(ServerPlayerEntity owner,BlockPos room) {
        if (homeDay!=day() || !leftHome || lastSketch==day() || teto.mode()!=TetoMode.STAY
                || owner.getEntityWorld()!=teto.getEntityWorld() || room.isWithinDistance(owner.getEntityPos(),36)
                || !room.isWithinDistance(teto.getEntityPos(),8) || !house.sheltered(teto) || teto.isOnFire()
                || teto.isSleeping() || teto.isOffended() || teto.isFrightened() || teto.isEscapingFluid()
                || teto.isCalled() || teto.getTarget()!=null || teto.nearbyHostiles()>0 || teto.isTired()
                || teto.hasPassengers() || teto.hasVehicle() || !teto.getNavigation().isIdle()) {
            sketchFinish=0;
            return;
        }
        if (sketchFinish!=0) {
            if (teto.visualAction()!=TetoAction.SKETCH || teto.actionTicks()==0) { sketchFinish=0; return; }
            if (teto.age<sketchFinish) return;
            sketchFinish=0;
            boolean fish=sawFish && teto.getRandom().nextInt(10)<5+fishPreference;
            if (TetoSketch.draw(teto,sketchPractice,fish)) {
                drewFish=fish;
                lastSketch=day();
                sketchPractice++;
                teto.remember("sketch");
                thought("sketched",Items.FILLED_MAP);
            }
        } else if (teto.age%100==0 && !teto.isBusyWithAction() && !teto.visualAction().isWork()
                && teto.tetoInventory().countBackpack(Items.PAPER)>0) {
            teto.showWork(TetoAction.SKETCH,100,new ItemStack(Items.FEATHER));
            sketchFinish=teto.age+80;
        }
    }

    void cancelHandoff() {
        habits.cancel();
        if (evening != null) clearQuestion();
        if (teto.visualAction() == TetoAction.PACK_LUNCH || teto.visualAction() == TetoAction.LANTERN_WELCOME)
            teto.clearVisualAction();
    }

    void modeChanged() {
        cancelHandoff();
        homeDay = NONE;
        sketchFinish = 0;
        leftHome = false;
        if (question == Question.HOME_DAY) clearQuestion();
    }

    private boolean canStay(ServerPlayerEntity owner, BlockPos room) {
        return teto.mode() == TetoMode.FOLLOW && !teto.journey.underway() && !teto.outing.busy()
                && !teto.isCalled() && !teto.isFrightened() && teto.nearbyHostiles()==0 && !teto.isOffended()
                && room != null && near(owner,room) && house.sheltered(teto) && teto.squaredDistanceTo(owner)<=25;
    }

    private void resume(ServerPlayerEntity owner, BlockPos room) {
        if (homeDay == NONE) return;
        if (teto.mode()!=TetoMode.STAY) { modeChanged(); return; }
        if (room == null || !room.isWithinDistance(teto.getEntityPos(),26)) return;
        if (owner.getEntityWorld()!=teto.getEntityWorld() || !room.isWithinDistance(owner.getEntityPos(),36)) {
            leftHome=true;
            return;
        }
        if ((leftHome || day()!=homeDay || time()>=11500) && near(owner,room) && safe(owner)) {
            teto.setMode(TetoMode.FOLLOW);
            if (lastSketch==day() && question==null) ask(owner,Question.SKETCH,"show_sketch",room,null);
            else say(owner,"resume");
        }
    }
    private String morningNote = "";
    private Question question;
    private int token;
    private long expires, approachUntil, nextStep;
    private GlobalPos proposedRoom;
    private BlockPos proposedPot;
    private Path approach;
    private TetoAction gesture;

    TetoRoutine(TetoEntity teto) {
        this.teto = teto;
        house = new TetoHouse(teto);
    }

    boolean busy() { return question != null || approachUntil != 0; }
    private long now() { return teto.getEntityWorld().getTime(); }
    private long day() { return Math.floorDiv(teto.getEntityWorld().getTimeOfDay(), TetoEntity.DAY_TICKS); }
    private int time() { return Math.floorMod(teto.getEntityWorld().getTimeOfDay(), TetoEntity.DAY_TICKS); }
    private long last(Event event) { return days.getOrDefault(event, NONE); }
    private boolean today(Event event) { return last(event) == day(); }
    private void mark(Event event) { days.put(event, day()); }
    private boolean married() { return teto.progression.isMarried(); }
    private int hearts() { return teto.progression.isRomanceUnlocked() ? teto.progression.getLevel(SkillBranch.ROMANCE) : 0; }
    private boolean ready() { return prepared != NONE && day() > prepared && day() >= later; }
    private boolean anniversary() { return wedding != NONE && day() > wedding && (day() - wedding) % 7 == 0; }
    boolean celebrationDay() { return married() && (wedding == NONE || day() - wedding < 3 || anniversary()); }

    boolean safe(ServerPlayerEntity owner) {
        return safe(owner, false);
    }

    boolean safe(ServerPlayerEntity owner, boolean constructingRink) {
        return !teto.solitude.active() && !teto.bond.leaving() && teto.sharedSafe(owner, constructingRink ? 32 : 10) && !owner.isOnFire()
                && !teto.isOnFire() && !teto.isRegrouping() && !owner.isSubmergedInWater() && !teto.isTouchingWater()
                && owner.hurtTime == 0 && teto.hurtTime == 0 && !teto.pastimes.finishingDay() && !teto.pastimes.busy()
                && !teto.kitchen.busy() && !teto.kitchen.waiting() && !teto.longKiss.busy() && !teto.romance.celebrating()
                && !teto.journey.pending() && !teto.journey.celebrating() && (constructingRink || teto.canSee(owner));
    }

    private boolean free(ServerPlayerEntity owner) {
        return !busy() && !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.dialogue.occupied() && safe(owner);
    }

    private boolean near(ServerPlayerEntity owner, BlockPos room) {
        if (room == null || owner.getEntityWorld() != teto.getEntityWorld()) return false;
        var bed = house.pillow(owner, room);
        return together(owner, room) || bed != null && together(owner, bed);
    }

    private boolean together(ServerPlayerEntity owner, BlockPos bed) {
        return bed.isWithinDistance(owner.getEntityPos(), 12) && bed.isWithinDistance(teto.getEntityPos(), 12);
    }

    private void pause() {
        next = now() + 1800;
        teto.dialogue.pause();
        teto.chatCooldown = Math.max(teto.chatCooldown, 240);
    }

    private void say(ServerPlayerEntity owner, String line) {
        TetoDialogue.tell(owner, "home_" + line);
        teto.diary.exchange("home_life", TALK + line);
        pause();
    }

    private void thought(String key, Item item) {
        teto.diary.exchange("home_thought", DIARY + key, item);
    }

    private void ask(ServerPlayerEntity owner, Question kind, String key, BlockPos room, BlockPos pot) {
        question = kind;
        proposedRoom = GlobalPos.create(owner.getEntityWorld().getRegistryKey(), room);
        proposedPot = pot;
        token = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        expires = now() + (kind == Question.EVENING ? HomeEvening.ANSWER_TICKS : 600);
        var line = TetoDialogue.line("home_" + key);
        if (pot != null) {
            house.point(owner, pot);
            line.append(" (" + pot.toShortString() + ")");
        }
        if (kind == Question.HOME_DAY) {
            line.append(TetoDialogue.button(token,"home_rest_yes",teto.getId()));
            line.append(TetoDialogue.button(token,"home_help",teto.getId()));
            owner.sendMessage(line.append(TetoDialogue.button(token,"home_draw",teto.getId())),false);
            teto.diary.exchange("home_plan",TALK+key);
            pause();
            return;
        }
        line.append(TetoDialogue.button(token, kind == Question.POT ? "home_plant" : "home_yes", teto.getId()));
        if (kind == Question.PICNIC) line.append(TetoDialogue.button(token, "home_later", teto.getId()));
        owner.sendMessage(line.append(TetoDialogue.button(token, "home_no", teto.getId())), false);
        if (kind != Question.EVENING) teto.diary.exchange("home_plan", TALK + key, pot == null ? null : gift);
        pause();
    }

    private void clearQuestion() {
        if (evening != null) {
            if (evening.owns(teto.visualAction(), teto.actionTotalTicks())) teto.clearVisualAction();
            evening = null;
        }
        token = 0;
        question = null;
        proposedRoom = null;
        proposedPot = null;
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice) {
        if (question == null || token == 0 || token != id || now() >= expires || !teto.isOwner(owner) || !safe(owner)) return false;
        if (question == Question.EVENING) {
            if (!"home_yes".equals(choice) && !"home_no".equals(choice)) return false;
            if (!eveningCurrent(owner) || teto.visualAction() != TetoAction.IDLE) {
                clearQuestion();
                return false;
            }
            if ("home_no".equals(choice)) {
                clearQuestion();
                TetoDialogue.tell(owner, "home_evening_decline");
            } else {
                token = 0; // Keep the routine occupied, but consume both buttons before the first pose.
                if (!evening.accept()) return false;
                eveningPose(owner);
            }
            return true;
        }
        if (question == Question.SKETCH) {
            boolean liked=choice.equals("home_yes");
            if (!liked && !choice.equals("home_no")) return false;
            clearQuestion();
            fishPreference=Math.clamp(fishPreference+(drewFish==liked?1:-1),-4,4);
            say(owner,liked?"sketch_frame":"sketch_retry");
            teto.diary.note(liked?"sketch_liked":"sketch_retry");
            return true;
        }
        if (question == Question.HOME_DAY) {
            var current = teto.home.destination(false);
            if (!canStay(owner,current) || !proposedRoom.pos().equals(current)
                    || !proposedRoom.dimension().equals(owner.getEntityWorld().getRegistryKey())) return false;
            if (choice.equals("home_draw")) {
                if (now() >= nextChat) { say(owner,"draw_plan"); nextChat = now()+100; }
                return true;
            }
            boolean rest = choice.equals("home_rest_yes") || choice.equals("home_yes");
            if (!rest && !choice.equals("home_no") && !choice.equals("home_help")) return false;
            clearQuestion();
            if (rest) {
                teto.setMode(TetoMode.STAY);
                homeDay = day();
                say(owner,"stay_today");
            } else say(owner,"come_along");
            return true;
        }
        boolean yes = (question == Question.POT ? "home_plant" : "home_yes").equals(choice);
        boolean defer = question == Question.PICNIC && "home_later".equals(choice);
        if (!yes && !defer && !"home_no".equals(choice)) return false;
        var kind = question;
        var room = proposedRoom;
        var pos = proposedPot;
        clearQuestion(); // Consume the button before any inventory, chat or world side effects.
        BlockPos current = teto.home.destination(false);
        if (!free(owner) || !room.dimension().equals(owner.getEntityWorld().getRegistryKey()) || !room.pos().equals(current)
                || !near(owner, current) || hearts() < 1) return false;
        if (defer) {
            later = day() + 1;
            agreed = true;
            say(owner, "defer");
        } else if (!yes) {
            if (kind == Question.PICNIC || kind == Question.TOMORROW) finishPlan();
            say(owner, kind == Question.POT ? "keep" : "decline");
        } else switch (kind) {
            case BREAKFAST -> serve(owner, false);
            case TOMORROW -> {
                if (!married() || prepared == NONE) return false;
                agreed = true;
                say(owner, "agreed");
            }
            case PICNIC -> {
                if (!ready()) return false;
                agreed = true;
                serve(owner, true);
            }
            case POT -> {
                if (pos == null || !house.plant(owner, pos, gift)) say(owner, "changed");
                else {
                    mark(Event.PLANT);
                    planted = gift;
                    corner = GlobalPos.create(room.dimension(), pos);
                    teto.setVisualAction(TetoAction.TEND_FLOWER, 58);
                    say(owner, "planted");
                    thought("corner", planted);
                }
            }
        }
        return true;
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (evening != null && teto.isOwner(owner) && (text.equals("стоп") || text.equals("отмена")
                || text.equals("хватит") || text.equals("stop") || text.equals("cancel"))) {
            clearQuestion();
            return true;
        }
        if (question != null) {
            if (question == Question.HOME_DAY) {
                if (text.equals("конечно отдыхай") || text.equals("конечно, отдыхай") || text.equals("rest today")) return reply(owner,token,"home_rest_yes");
                if (text.equals("мне нужна твоя помощь") || text.equals("i need your help")) return reply(owner,token,"home_help");
                if (text.equals("а что ты рисуешь") || text.equals("what are you drawing")) return reply(owner,token,"home_draw");
            }
            if (question == Question.SKETCH) {
                if (text.equals("мне нравится") || text.equals("красиво") || text.equals("i like it")) return reply(owner,token,"home_yes");
                if (text.equals("не нравится") || text.equals("i don't like it")) return reply(owner,token,"home_no");
            }
            String choice = switch (text) {
                case "да", "давай", "yes", "ок", "ok" -> "home_yes";
                case "нет", "не надо", "no" -> "home_no";
                case "потом", "завтра", "tomorrow", "later" -> "home_later";
                default -> "";
            };
            if (question == Question.POT && choice.equals("home_yes")) {
                if (safe(owner) && now() >= nextChat) {
                    nextChat = now() + 100;
                    TetoDialogue.tell(owner, "home_button");
                }
                return true;
            }
            return !choice.isEmpty() && reply(owner, token, choice);
        }
        if (!safe(owner) || hearts() < 1) return false;
        if (teto.visualAction() == TetoAction.DESK_NAP && (text.equals("отдыхай") || text.equals("я рядом")
                || text.equals("rest well") || text.equals("i'm here"))) {
            if (!today(Event.CARE)) {
                mark(Event.CARE);
                thought("care", null);
                teto.addEmotion(6, -4, 0, 0);
            }
            return true;
        }
        if (!free(owner)) return false;
        BlockPos room = teto.home.destination(false);
        boolean home = near(owner, room);
        switch (text) {
            case "завтрак", "позавтракаем", "завтрак на двоих", "breakfast", "let's have breakfast" -> {
                if (now() < nextChat) return true;
                if (!home) say(owner, "at_home");
                else serve(owner, false);
            }
            case "что тебе принести", "маленькая просьба", "нужен цветок", "what can i bring you", "little favor" -> {
                if (now() < nextChat) return true;
                if (!home) say(owner, "at_home");
                else if (today(Event.GIFT) || showPot) show(owner, room);
                else request(owner);
            }
            case "покажи горшок", "покажи место", "куда посадить", "укрась дом", "show me the pot", "decorate our home" -> {
                if (now() < nextChat) return true;
                if (!home) say(owner, "at_home");
                else if (gift == null) request(owner);
                else show(owner, room);
            }
            case "помнишь подарок", "помнишь мой подарок", "remember my gift" -> {
                if (now() < nextChat) return true;
                Item memory = gift != null ? gift : keepsake;
                if (memory == null) return false;
                owner.sendMessage(TetoDialogue.line("home_memory").append(" ").append(memory.getName()), false);
                teto.diary.exchange("home_gift", TALK + "memory", memory);
                pause();
            }
            case "планы на завтра", "какие планы", "о чем мечтаешь", "сюрприз", "домашний пикник",
                    "plans for tomorrow", "what do you dream of", "surprise", "picnic at home" -> {
                if (now() < nextChat) return true;
                if (ready() && home && time() < 11500) invite(owner, room);
                else say(owner, agreed ? "agreed" : idea != NONE ? "secret" : "dream");
            }
            case "спокойной ночи", "доброй ночи", "поцелуй на ночь", "good night", "goodnight", "goodnight kiss" -> {
                if (today(Event.NIGHT) || teto.pastimes.finishingDay()) return true;
                if (time() < 11000 || !home) return false;
                bedtime(owner);
            }
            default -> { return false; }
        }
        nextChat = now() + 100;
        return true;
    }

    private void request(ServerPlayerEntity owner) {
        requested = day() + 2;
        mark(Event.ASK);
        say(owner, "flower");
    }

    boolean offer(ServerPlayerEntity owner, ItemStack held) {
        if (requested == NONE || requested < day() || today(Event.GIFT) || owner.isSneaking() || held.isEmpty() || hearts() < 1
                || held != owner.getMainHandStack() && held != owner.getOffHandStack() || TetoHouse.planted(held.getItem()) == null
                || !free(owner) || !near(owner, teto.home.destination(false)) || teto.squaredDistanceTo(owner) > 16) return false;
        if (teto.flowerCooldown > 0 || !house.keep(held)) {
            if (now() >= nextChat) {
                nextChat = now() + 100;
                TetoDialogue.tell(owner, teto.flowerCooldown > 0 ? "home_wait" : "home_space");
            }
            return true;
        }
        gift = held.getItem();
        if (!owner.isCreative()) held.decrement(1);
        mark(Event.GIFT);
        requested = NONE;
        showPot = true;
        teto.flowerCooldown = TetoEntity.FLOWER_COOLDOWN_TICKS;
        teto.addProgressionStat(StatType.FLOWERS_GIVEN, 1);
        teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
        teto.progression.addSkillXp(SkillBranch.ROMANCE, 8);
        teto.bond.gain(2);
        teto.addEmotion(10, -5, 0, 0);
        teto.remember("flower");
        teto.fulfillWish("flower", owner);
        teto.noteAffection();
        teto.care.affection();
        if (close(owner)) kiss(owner, false);
        else teto.showWork(TetoAction.TEND_FLOWER, 42, new ItemStack(gift));
        say(owner, "thanks");
        thought("gift", gift);
        next = now() + 100;
        return true;
    }

    private void show(ServerPlayerEntity owner, BlockPos room) {
        showPot = false;
        var spot = house.pot(owner, gift);
        if (spot == null) say(owner, "need_pot");
        else ask(owner, Question.POT, "pot", room, spot);
    }

    private void finishPlan() {
        agreed = false;
        idea = prepared = NONE;
        menu = null;
        later = 0;
        nextDream = day() + (teto.personality.prefers("home") ? 4 : 6);
    }

    private void serve(ServerPlayerEntity owner, boolean picnic) {
        if (picnic ? !ready() || time() >= 11500 : time() >= 4000 || today(Event.BREAKFAST) || today(Event.PICNIC)) {
            if (picnic) later = day() + 1;
            say(owner, picnic ? "defer" : "tomorrow");
            return;
        }
        if (teto.care.bloated() || teto.squaredDistanceTo(owner) > 25) {
            say(owner, teto.care.bloated() ? "full" : "closer");
            return;
        }
        boolean rain = picnic && owner.getEntityWorld().isRaining();
        if (rain && (!house.sheltered(teto) || !house.sheltered(owner))) {
            mark(Event.RAIN);
            say(owner, "inside");
            return;
        }
        var pair = house.portions(picnic ? menu : null);
        if (pair == null) {
            if (picnic) {
                mark(Event.DELAY);
                prepared = NONE;
                menu = null;
                later = day() + 1;
            }
            say(owner, picnic ? "missing" : "two");
            return;
        }
        Item food = pair.mine().getItem();
        teto.getLookControl().lookAt(owner, 30, 20);
        house.serve(owner, pair);
        mark(picnic ? Event.PICNIC : Event.BREAKFAST);
        if (picnic) {
            say(owner, rain ? "rain_picnic" : keepsake != null ? "gift_picnic" : "picnic");
            thought(keepsake == null ? "picnic" : "keepsake", keepsake == null ? food : keepsake);
            finishPlan();
        } else {
            say(owner, teto.personality.prefers("kindness") || owner.getHealth() < owner.getMaxHealth() ? "warm" : "breakfast");
            thought("breakfast", food);
        }
    }

    private void invite(ServerPlayerEntity owner, BlockPos room) {
        mark(Event.INVITE);
        boolean rain = owner.getEntityWorld().isRaining();
        if (agreed || teto.personality.trust() >= 65 && teto.personality.prefers("home")) serve(owner, true);
        else ask(owner, Question.PICNIC, rain ? "invite_rain" : "invite", room, null);
    }

    /** Pick a memento, check real provisions on another day, then surprise the owner on a third. */
    private boolean prepare(ServerPlayerEntity owner) {
        if (day() < nextDream || day() < later || prepared != NONE || today(Event.DELAY)) return false;
        if (idea == NONE) {
            if (!married() && teto.personality.trust() < 35 && !teto.personality.prefers("home")) return false;
            idea = day();
            if (planted != null || gift != null) keepsake = planted != null ? planted : gift;
            thought(keepsake == null ? "dream" : "inspiration", keepsake);
            if (keepsake != null) house.tend(owner, corner, planted);
            return true;
        }
        if (day() <= idea) return false;
        var pair = house.portions(null);
        if (pair == null) return false;
        menu = pair.mine().getItem();
        prepared = day();
        teto.showWork(TetoAction.SHARE_MEAL, 40, pair.mine());
        thought("prepare", menu);
        return true;
    }

    private void observeReturn(ServerPlayerEntity owner, BlockPos room) {
        if (room != null) {
            var current = GlobalPos.create(teto.getEntityWorld().getRegistryKey(), room);
            if (!current.equals(address)) {
                habits.reset();
                address = current;
                awaySince = NONE;
                returnUntil = 0;
            }
        }
        if (address == null) return;
        // A trip taken together isn't a wait at the door.
        if (!address.dimension().equals(teto.getEntityWorld().getRegistryKey())
                || !address.pos().isWithinDistance(teto.getEntityPos(), 26)) {
            awaySince = NONE;
            returnUntil = 0;
            return;
        }
        boolean far = !address.dimension().equals(owner.getEntityWorld().getRegistryKey())
                || !address.pos().isWithinDistance(owner.getEntityPos(), 36);
        if (far) {
            if (awaySince == NONE) {
                awaySince = now();
                habits.departing(day(), time());
            }
            returnUntil = 0;
        } else if (awaySince != NONE && room != null && near(owner, room)) {
            if (now() - awaySince >= OUTING) {
                habits.confirm();
                returnUntil = now() + 800;
                late = time() >= 11000 || now() - awaySince >= 7200;
            }
            awaySince = NONE;
        }
    }

    private void welcome(ServerPlayerEntity owner) {
        returnUntil = 0;
        mark(Event.WELCOME);
        boolean hurt = owner.getHealth() < owner.getMaxHealth() * .8F;
        boolean tired = teto.fatigue >= 65 || teto.getHealth() < teto.getMaxHealth() * .6F || teto.sadness >= 50;
        boolean fed = hurt && house.bringFood(owner);
        var lantern = teto.tetoInventory().findBackpack(stack -> stack.isOf(net.minecraft.item.Items.LANTERN)
                || stack.isOf(net.minecraft.item.Items.SOUL_LANTERN));
        boolean light = late && !hurt && !tired && !lantern.isEmpty();
        boolean helmet = close(owner) && !owner.getEquippedStack(EquipmentSlot.HEAD).isEmpty();
        boolean behind = close(owner) && teto.personality.trust() >= 70 && !tired && !hurt
                && Vec3d.fromPolar(0, owner.getYaw()).dotProduct(teto.getEntityPos().subtract(owner.getEntityPos())) < -.45;
        teto.getLookControl().lookAt(owner, 35, 25);
        if (light) {
            teto.showWork(TetoAction.LANTERN_WELCOME, 64, lantern);
            teto.remember("lantern_welcome");
            say(owner, "lantern");
        } else if (!fed) {
            gesture = helmet ? TetoAction.FIX_HELMET : behind ? TetoAction.BACK_HUG : null;
            teto.setVisualAction(gesture == null ? TetoAction.HOME_WELCOME : gesture, 46);
        }
        if (!light) say(owner, fed ? "food" : hurt ? "hurt" : tired ? "tired" : late ? "late" : "welcome");
        if (!light && behind && !helmet) teto.attention.hugged();
        thought(late || hurt ? "relief" : "welcome", null);
        if (ready()) {
            if (hurt || tired || late) {
                later = day() + 1;
                mark(Event.DELAY);
            }
            followUp = now() + 180;
        }
    }

    private boolean close(ServerPlayerEntity owner) {
        return teto.squaredDistanceTo(owner) <= 3.24 && Math.abs(teto.getY() - owner.getY()) < 1 && teto.canSee(owner);
    }

    private void kiss(ServerPlayerEntity owner, boolean night) {
        teto.getNavigation().stop();
        teto.romance.faceHugPartner(owner);
        boolean lips = married() && night;
        gesture = lips ? TetoAction.GOODNIGHT_LIPS : TetoAction.GOODNIGHT_CHEEK;
        teto.setVisualAction(gesture, lips ? 48 : hearts() >= 2 ? 36 : 24);
        teto.attention.kissed(false);
        teto.noteAffection();
        teto.addEmotion(6, -3, 0, 0);
        owner.getEntityWorld().spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getEyeY(), teto.getZ(), 2, .12, .1, .12, 0);
        if (night) {
            mark(Event.NIGHT);
            say(owner, lips ? "night_lips" : "night_cheek");
            thought(teto.sadness > teto.joy ? "quiet" : "night", null);
        }
    }

    private void stopApproach() {
        if (approach != null && teto.getNavigation().getCurrentPath() == approach) teto.getNavigation().stop();
        approach = null;
        approachUntil = 0;
    }

    private void bedtime(ServerPlayerEntity owner) {
        if (close(owner)) kiss(owner, true);
        else if (teto.mode() == TetoMode.FOLLOW && now() >= nextStep) {
            approachUntil = now() + 100;
            nextStep = now();
        }
    }

    private void contact(ServerPlayerEntity owner) {
        if (gesture != null) {
            if (teto.visualAction() != gesture) gesture = null;
            else if (!safe(owner) || !close(owner) || hearts() < 1
                    || gesture == TetoAction.FIX_HELMET && owner.getEquippedStack(EquipmentSlot.HEAD).isEmpty()) {
                teto.clearVisualAction();
                gesture = null;
            } else teto.romance.faceHugPartner(owner);
        }
        if (approachUntil == 0) return;
        if (now() >= approachUntil || today(Event.NIGHT) || time() < 11000 || teto.mode() != TetoMode.FOLLOW
                || !safe(owner) || hearts() < 1 || teto.busyPose() || teto.visualAction().isWork() || !near(owner, teto.home.destination(false))) {
            stopApproach();
            nextStep = now() + 200;
        } else if (close(owner)) {
            stopApproach();
            kiss(owner, true);
        } else if (now() >= nextStep) {
            nextStep = now() + 10;
            var nav = teto.getNavigation();
            if (nav.startMovingTo(owner, 1.0)) approach = nav.getCurrentPath();
        }
    }

    private void eveningNote(ServerPlayerEntity owner, BlockPos room) {
        if (today(Event.NOTE) || today(Event.GAMES) || time() < 12000 || teto.isSleeping() || teto.isOffended() || teto.isFrightened()
                || teto.getTarget() != null || teto.nearbyHostiles() > 0 || teto.isOnFire() || teto.isEscapingFluid()
                || teto.kitchen.busy() || teto.pastimes.busy() || teto.pastimes.finishingDay() || teto.life.dating()) return;
        boolean missed = !today(Event.NIGHT) && (owner.isSleeping() || !near(owner, room) || time() >= 12500);
        if (!missed && !(married() && today(Event.NIGHT) && (today(Event.ANNIVERSARY) || agreed || today(Event.PICNIC)))) return;
        var pillow = house.pillow(owner, room);
        if (!room.isWithinDistance(teto.getEntityPos(), 10) && (pillow == null || !pillow.isWithinDistance(teto.getEntityPos(), 10))) return;
        String note = anniversary() ? "anniversary" : today(Event.PICNIC) ? "picnic" : today(Event.PLANT) ? "flower"
                : today(Event.BREAKFAST) ? "breakfast" : today(Event.WELCOME) ? "welcome" : agreed ? "plan" : "missed";
        String key = "talk.tetogotchi.home_note_" + note;
        morningNote = house.leaveNote(owner, pillow, key) ? "" : note;
        teto.diary.exchange("home_note", key);
        mark(Event.NOTE);
    }

    private void nap(ServerPlayerEntity owner, BlockPos room) {
        if (awaySince == NONE || now() - awaySince < OUTING || today(Event.REST) || time() < 9300 || time() >= 11900
                || !room.isWithinDistance(teto.getEntityPos(), 8) || owner.isSleeping() || teto.isBusyWithAction()
                || teto.visualAction().isWork() || teto.isSleeping() || teto.isResting() || teto.isHeadingToBed() || teto.isOffended()
                || teto.isFrightened() || teto.isCalled() || teto.isOnFire() || teto.isEscapingFluid() || teto.isTouchingWater()
                || teto.getTarget() != null || teto.nearbyHostiles() > 0 || !teto.getNavigation().isIdle() || teto.age % 100 != 0) return;
        var desk = house.desk();
        if (desk == null) return;
        teto.getLookControl().lookAt(desk.getX() + .5, desk.getY() + .8, desk.getZ() + .5, 24, 16);
        teto.setVisualAction(TetoAction.DESK_NAP, 160);
        mark(Event.REST);
        thought("nap", null);
    }

    private boolean portraitReady(ServerPlayerEntity owner, BlockPos room) {
        return safe(owner) && hearts() >= 1 && !owner.isDisconnected() && !owner.isUsingItem()
                && owner.currentScreenHandler == owner.playerScreenHandler && !owner.isTouchingWater()
                && owner.isOnGround() && teto.isOnGround() && teto.squaredDistanceTo(owner) <= 9
                && Math.abs(owner.getY() - teto.getY()) < 1 && near(owner, room)
                && house.sheltered(teto) && house.sheltered(owner) && !owner.getEntityWorld().isThundering()
                && !teto.wantsSpace() && !teto.canApologize() && !teto.solitude.celebrating()
                && teto.sadness <= 35 && teto.fatigue <= 60 && !teto.isTired() && !teto.isSleepy()
                && !teto.isWeakFromHunger() && !teto.care.bloated() && !teto.isDiabetic() && teto.coldAppearance() == 0
                && !teto.hasStatusEffect(StatusEffects.POISON) && !owner.hasStatusEffect(StatusEffects.POISON)
                && !teto.dialogue.occupied() && !teto.dream.waitingForOwner() && !BirthdayConfig.awaitingReply()
                && !teto.support.busy() && !teto.aid.busy() && !teto.journey.underway() && !teto.outing.busy()
                && !teto.winterGames.busy() && !teto.surprise.busy() && !teto.fireworks.active()
                && !WinterCalendar.festive(WinterCalendar.now().toLocalDate()) && teto.currentWish().isEmpty()
                && !showPot && requested < day() && !ready() && !teto.tetoInventory().findBackpack(teto.diary::owns).isEmpty();
    }

    private boolean eveningCurrent(ServerPlayerEntity owner) {
        return evening.current(owner.getUuid(), day(), married(), time(), now())
                && proposedRoom.dimension().equals(owner.getEntityWorld().getRegistryKey())
                && proposedRoom.pos().equals(teto.home.destination(false)) && portraitReady(owner, proposedRoom.pos());
    }

    private void eveningPose(ServerPlayerEntity owner) {
        var stage = evening.stage();
        teto.getNavigation().stop();
        switch (stage) {
            case DRAW, WRITE -> teto.showWork(stage.action, stage.ticks, new ItemStack(Items.FEATHER));
            case HIDE -> teto.setVisualAction(stage.action, stage.ticks);
            case SHOW -> {
                // Only the loose sheet is visible. Never sync the contents of her private book as a prop.
                teto.showWork(stage.action, stage.ticks, new ItemStack(Items.PAPER));
                TetoDialogue.tell(owner, "home_evening_show");
            }
            default -> throw new IllegalStateException("No evening pose for " + stage);
        }
    }

    private void tickEvening(ServerPlayerEntity owner) {
        var before = evening.stage();
        if (before == HomeEvening.Stage.WAIT && now() >= expires || !eveningCurrent(owner)) {
            clearQuestion();
            return;
        }
        var stage = evening.observe(now(), teto.visualAction(), teto.actionTotalTicks(), teto.actionTicks());
        if (stage == HomeEvening.Stage.CANCELLED) {
            clearQuestion();
        } else if (stage == HomeEvening.Stage.DONE) {
            clearQuestion();
            teto.remember("sketch");
            thought(married() ? "evening_pair" : "evening_portrait", null);
            TetoDialogue.tell(owner, married() ? "home_evening_pair" : "home_evening_portrait");
        } else {
            if (stage != before) eveningPose(owner);
            teto.getLookControl().lookAt(owner, 24, 16);
        }
    }

    private void quiet(ServerPlayerEntity owner, BlockPos room) {
        mark(Event.EVENING);
        if (owner.getEntityWorld().isRaining()) {
            var window = house.window();
            boolean storm = owner.getEntityWorld().isThundering();
            if (window != null) {
                teto.getLookControl().lookAt(window.getX() + .5, window.getY() + .5, window.getZ() + .5, 26, 18);
                teto.setVisualAction(TetoAction.WINDOW_RAIN, 110);
            }
            if (storm || window != null) {
                say(owner, storm ? "thunder" : "window");
                return;
            }
        }
        if (HomeEvening.canOffer(time()) && teto.visualAction() == TetoAction.IDLE && portraitReady(owner, room)
                && teto.getRandom().nextInt(4) == 0) {
            evening = new HomeEvening(owner.getUuid(), day(), married(), now());
            ask(owner, Question.EVENING, married() ? "evening_ask_pair" : "evening_ask", room, null);
        } else if (house.tend(owner, corner, planted)) {
            thought("tend", planted);
        } else if (teto.sadness > 35 || teto.fatigue > 60) {
            say(owner, "alone");
        } else if (married() && teto.personality.trust() >= 60 && teto.getRandom().nextBoolean()) {
            say(owner, "evening");
        } else {
            var diary = teto.tetoInventory().findBackpack(teto.diary::owns);
            if (!diary.isEmpty()) {
                teto.showWork(TetoAction.WRITE_DIARY, 100, diary);
                thought(teto.joy >= teto.sadness ? "happy" : "quiet", null);
            }
        }
    }

    void tick(ServerPlayerEntity owner) {
        habits.contact(teto, owner);
        if (married()) {
            if (wedding == NONE) wedding = day();
        } else wedding = NONE;
        if (teto.pastimes.finishingDay()) {
            mark(Event.GAMES);
            mark(Event.NIGHT);
        }
        contact(owner);
        if (evening != null) {
            tickEvening(owner);
            return;
        }
        if (question != null && (now() >= expires || !safe(owner) || hearts() < 1
                || question == Question.HOME_DAY && teto.journey.underway())) clearQuestion();
        if (homeDay != NONE && teto.age % 20 == 0) resume(owner,teto.home.destination(false));
        if (teto.age % 20 != 0 || busy() || hearts() < 1 || teto.newYear.waiting()) return;
        BlockPos room = teto.home.destination(false);
        observeReturn(owner, room);
        if (room == null) return;
        eveningNote(owner, room);
        if (!near(owner, room)) {
            sketch(owner,room);
            nap(owner, room);
            return;
        }
        if (!free(owner)) return;
        if (returnUntil > now() && !today(Event.WELCOME) && house.threshold(owner)) {
            welcome(owner);
            return;
        }
        if (now() >= next && !teto.dialogue.busy() && !ready() && house.sheltered(teto) && close(owner)
                && habits.pack(teto, day(), time())) {
            pause();
            return;
        }
        int clock = time();
        if (followUp != 0 && now() >= followUp) {
            followUp = 0;
            if (today(Event.WELCOME) && !today(Event.NIGHT)) {
                if (today(Event.DELAY) && later > day()) say(owner, "defer");
                else if (ready() && clock < 11500) invite(owner, room);
                return;
            }
        }
        if (clock >= 11500 && clock < 12800 && !today(Event.NIGHT) && !today(Event.NOTE)) {
            bedtime(owner);
            return;
        }
        if (showPot && now() >= next) {
            show(owner, room);
            return;
        }
        if (now() < next || teto.dialogue.busy() || clock >= 11500) return;
        if (!morningNote.isEmpty() && !today(Event.NOTE)) {
            say(owner, "note_" + morningNote);
            morningNote = "";
        } else if (last(Event.CARE) != NONE && last(Event.CARE) == day() - 1 && !today(Event.THANKS) && clock < 4000) {
            mark(Event.THANKS);
            say(owner, "rested");
        } else if (anniversary() && !today(Event.ANNIVERSARY)) {
            mark(Event.ANNIVERSARY);
            teto.addEmotion(16, -6, 0, 0);
            teto.setVisualAction(TetoAction.HOME_WELCOME, 56);
            owner.sendMessage(TetoDialogue.line("home_anniversary").append(" " + (day() - wedding)), false);
            thought("anniversary", null);
            pause();
        } else if (clock>=900 && clock<3200 && !ready() && !today(Event.HOME_DAY) && canStay(owner,room)) {
            mark(Event.HOME_DAY);
            if (teto.getRandom().nextInt(5)==0) ask(owner,Question.HOME_DAY,"stay_ask",room,null);
        } else if (ready() && !today(Event.INVITE) && clock >= 1800 && teto.squaredDistanceTo(owner) <= 25) {
            invite(owner, room);
        } else if (ready() && today(Event.RAIN) && teto.squaredDistanceTo(owner) <= 25 && !teto.care.bloated()
                && house.sheltered(owner) && house.sheltered(teto)) {
            days.remove(Event.RAIN);
            serve(owner, true);
        } else if (clock >= 220 && clock < 4000 && !ready() && !today(Event.BREAKFAST) && !today(Event.INVITE)
                && !teto.care.bloated() && teto.squaredDistanceTo(owner) <= 25 && house.portions(null) != null) {
            mark(Event.INVITE);
            ask(owner, Question.BREAKFAST, "ask_breakfast", room, null);
        } else if (clock >= 4000 && clock < 9400 && !today(Event.AFTERNOON)) {
            mark(Event.AFTERNOON);
            if (!prepare(owner) && requested < day() && (last(Event.ASK) == NONE || day() - last(Event.ASK) >= 5)
                    && !today(Event.GIFT) && !today(Event.PICNIC)) request(owner);
        } else if (clock >= 9400 && !today(Event.EVENING)) {
            if (married() && prepared == day() && !agreed) {
                mark(Event.EVENING);
                ask(owner, Question.TOMORROW, "plan", room, null);
            } else quiet(owner, room);
        }
    }

    void write(WriteView out) {
        habits.write(out);
        out.putLong("LastSketch",lastSketch);
        out.putBoolean("SketchSawFish",sawFish);
        out.putBoolean("SketchDrewFish",drewFish);
        out.putInt("SketchTaste",fishPreference);
        out.putInt("SketchPractice",sketchPractice);
        out.putLong("HouseStayDay",homeDay);
        out.putBoolean("HouseLeft",leftHome);
        days.forEach((event, date) -> out.putLong("HouseDay" + event.name(), date));
        if (address != null) out.put("HouseAddress", GlobalPos.CODEC, address);
        if (corner != null) out.put("HouseCorner", GlobalPos.CODEC, corner);
        if (gift != null) out.putString("HouseGift", Registries.ITEM.getId(gift).toString());
        if (planted != null) out.putString("HousePlanted", Registries.ITEM.getId(planted).toString());
        if (keepsake != null) out.putString("HouseKeepsake", Registries.ITEM.getId(keepsake).toString());
        if (menu != null) out.putString("HouseMenu", Registries.ITEM.getId(menu).toString());
        out.putLong("HouseWedding", wedding);
        out.putLong("HouseAway", awaySince);
        out.putLong("HouseReturn", returnUntil);
        out.putLong("HouseFollowUp", followUp);
        out.putLong("HouseNext", next);
        out.putLong("HouseIdea", idea);
        out.putLong("HousePrepared", prepared);
        out.putLong("HouseNextDream", nextDream);
        out.putLong("HouseLater", later);
        out.putLong("HouseRequested", requested);
        out.putBoolean("HouseAgreed", agreed);
        out.putBoolean("HouseShowPot", showPot || question == Question.POT);
        out.putBoolean("HouseLate", late);
        out.putString("HouseNote", morningNote);
    }

    private static Item item(ReadView in, String key) {
        var id = Identifier.tryParse(in.getString(key, ""));
        return id == null ? null : Registries.ITEM.getOptionalValue(id).orElse(null);
    }

    void read(ReadView in) {
        habits.read(in);
        sketchFinish = 0;
        lastSketch = in.getLong("LastSketch",NONE);
        sawFish=in.getBoolean("SketchSawFish",false);
        drewFish=in.getBoolean("SketchDrewFish",false);
        fishPreference=Math.clamp(in.getInt("SketchTaste",0),-4,4);
        sketchPractice = Math.clamp(in.getInt("SketchPractice",0),0,1000000);
        homeDay = in.getLong("HouseStayDay",NONE);
        leftHome = in.getBoolean("HouseLeft",false);
        clearQuestion(); // An old click cannot grant permission after a reload.
        approach = null;
        gesture = null;
        approachUntil = nextStep = nextChat = 0;
        days.clear();
        for (var event : Event.values()) {
            long stamp = in.getLong("HouseDay" + event.name(), NONE);
            if (stamp >= 0) days.put(event, stamp);
        }
        address = in.read("HouseAddress", GlobalPos.CODEC).orElse(null);
        corner = in.read("HouseCorner", GlobalPos.CODEC).orElse(null);
        gift = item(in, "HouseGift");
        planted = item(in, "HousePlanted");
        keepsake = item(in, "HouseKeepsake");
        if (keepsake == null && gift == null) keepsake = item(in, "TetoLastFlower");
        menu = item(in, "HouseMenu");
        wedding = in.getLong("HouseWedding", NONE);
        awaySince = in.getLong("HouseAway", NONE);
        returnUntil = in.getLong("HouseReturn", 0);
        followUp = in.getLong("HouseFollowUp", 0);
        next = in.getLong("HouseNext", 0);
        idea = in.getLong("HouseIdea", NONE);
        prepared = menu == null || idea == NONE ? NONE : in.getLong("HousePrepared", NONE);
        nextDream = in.getLong("HouseNextDream", 0);
        later = in.getLong("HouseLater", 0);
        requested = in.getLong("HouseRequested", NONE);
        agreed = idea != NONE && in.getBoolean("HouseAgreed", false);
        showPot = gift != null && in.getBoolean("HouseShowPot", false);
        late = in.getBoolean("HouseLate", false);
        String note = in.getString("HouseNote", "");
        morningNote = switch (note) {
            case "anniversary", "picnic", "flower", "breakfast", "welcome", "plan", "missed" -> note;
            default -> "";
        };
    }
}
