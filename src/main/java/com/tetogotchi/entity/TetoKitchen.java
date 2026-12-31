package com.tetogotchi.entity;

import com.tetogotchi.compat.TetoCompat;
import com.tetogotchi.entity.TetoRecipes.Dish;
import com.tetogotchi.network.CookingPayload;
import com.tetogotchi.network.CookingPayload.Input;
import com.tetogotchi.network.CookingPayload.Kind;
import com.tetogotchi.network.CookingPayload.Outcome;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.CampfireBlock;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Cook using the companion's backpack only. Never remove food from somebody else's block inventory. */
public final class TetoKitchen {
    private static final Identifier POT = Identifier.of("farmersdelight", "cooking_pot");
    private static final Identifier STOVE = Identifier.of("farmersdelight", "stove");
    private static final TagKey<Block> HEAT = TagKey.of(RegistryKeys.BLOCK, Identifier.of("farmersdelight", "heat_sources"));
    private static final Set<Item> READY = Set.of(Items.COOKED_CHICKEN, Items.COOKED_BEEF, Items.COOKED_PORKCHOP,
            Items.COOKED_MUTTON, Items.COOKED_RABBIT, Items.COOKED_SALMON, Items.COOKED_COD,
            Items.MUSHROOM_STEW, Items.RABBIT_STEW, Items.BEETROOT_SOUP);
    private static final int PAGE_SIZE = 4;
    private static final int FIRST_TURN = 28, STIR = 46, SECOND_TURN = 62, SERVE = 86;
    private static final int READY_TIMEOUT = 100;
    private static final int REMINDER_DELAY = 140;
    private List<Dish> choices = List.of();
    private boolean together, promised;
    private int token, expires, page, promiseDelay, hits;
    private CookingPayload turn;
    private long sentAt, startedAt;

    static boolean isCooked(ItemStack stack) { return READY.contains(stack.getItem()); }
    private final TetoEntity teto;
    private BlockPos station;
    private Block stationBlock;
    private BlockEntity stationEntity;
    private Kind kind;
    private Dish dish;
    private boolean forOwner;
    private int firstVent;
    private int approach, cooking, nextRequest, nextTry, pending, timeLeft;

    TetoKitchen(TetoEntity teto) { this.teto = teto; }
    boolean busy() { return station != null; }
    boolean waiting() { return pending != 0 || token != 0; }

    private static boolean furnace(Block block) { return block == Blocks.FURNACE || block == Blocks.SMOKER; }

    private static boolean heated(ServerWorld world, BlockPos pos, Kind kind) {
        if (!world.isChunkLoaded(ChunkPos.toLong(pos))) return false;
        var state = world.getBlockState(pos);
        if (kind == Kind.FIRE) return CampfireBlock.isLitCampfire(state)
                && !POT.equals(Registries.BLOCK.getId(world.getBlockState(pos.up()).getBlock()));
        if (kind == Kind.OVEN) return state.getOrEmpty(Properties.LIT).orElse(false)
                && (furnace(state.getBlock()) || STOVE.equals(Registries.BLOCK.getId(state.getBlock())) && world.isAir(pos.up()));
        if (!POT.equals(Registries.BLOCK.getId(state.getBlock()))) return false;
        var heat = world.getBlockState(pos.down());
        return heat.isIn(HEAT) && heat.getOrEmpty(Properties.LIT).orElse(true);
    }

    // A forced LIT block state can outlive an empty burner. Read the vanilla timer at transaction
    // boundaries only; normal ticks check LIT and block entity identity without serializing inventory.
    private static boolean burning(ServerWorld world, BlockPos pos) {
        return world.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity oven && !oven.isRemoved()
                && oven.createNbt(world.getRegistryManager()).getShort("lit_time_remaining", (short) 0) > 0;
    }

    private boolean ovenRecipe(ServerWorld world, Block block, Dish roast) {
        if (!furnace(block) && !STOVE.equals(Registries.BLOCK.getId(block))) return true;
        if (roast.pot() || roast.inputs().size() != 1) return false;
        var bag = teto.tetoInventory();
        boolean matched = false;
        // Dish.consume can choose any matching slot. Every eligible variant must give this exact output.
        for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
            var stack = bag.getStack(slot);
            if (stack.isEmpty() || !roast.inputs().getFirst().test(stack)) continue;
            var input = new SingleStackRecipeInput(stack.copyWithCount(1));
            var recipe = block == Blocks.SMOKER ? world.getRecipeManager().getFirstMatch(RecipeType.SMOKING, input, world).orElse(null)
                    : block == Blocks.FURNACE ? world.getRecipeManager().getFirstMatch(RecipeType.SMELTING, input, world).orElse(null)
                    : world.getRecipeManager().getFirstMatch(RecipeType.CAMPFIRE_COOKING, input, world).orElse(null);
            if (recipe == null || !ItemStack.areEqual(recipe.value().craft(input, world.getRegistryManager()),
                    new ItemStack(roast.result(), roast.count()))) return false;
            matched = true;
        }
        return matched;
    }

    private boolean sameStation(ServerWorld world, boolean checkBurner) {
        return heated(world, station, kind) && world.getBlockState(station).isOf(stationBlock)
                && world.getBlockEntity(station) == stationEntity && (stationEntity == null || !stationEntity.isRemoved())
                && (!checkBurner || !furnace(stationBlock) || burning(world, station));
    }

    private boolean inReach(ServerWorld world, LivingEntity participant) {
        Vec3d target = Vec3d.ofCenter(station);
        Vec3d eyes = participant.getEyePos();
        if (eyes.squaredDistanceTo(target) > 7.3) return false;
        var hit = world.raycast(new RaycastContext(eyes, target, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, participant));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(station);
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        switch (text) {
            case "готовить вместе", "приготовим вместе", "приготовим еду вместе", "приготовим ужин вместе",
                    "готовим вместе", "готовить вдвоем", "приготовим вдвоем", "вместе приготовим", "поготовим вместе",
                    "совместная готовка", "cook together", "let's cook together" -> menu(owner, true);
            case "хочу кушать", "я хочу кушать", "хочу есть", "хочу поесть", "что приготовим", "меню",
                    "выбрать блюдо", "i'm hungry", "menu", "i want to eat" -> menu(owner, false);
            case "готовь сама", "приготовь сама", "cook alone" -> request(owner, true);
            case "отмени готовку", "отмена готовки", "перестань готовить", "cancel cooking", "stop cooking" -> {
                if (!teto.isOwner(owner) || !busy() && token == 0) return false;
                stop(owner, "qte_cancel");
            }
            case "приготовь", "приготовь поесть", "приготовь ужин", "приготовь еду", "приготовь обед", "готовить",
                    "приготовь что-нибудь", "я голоден", "я голодна", "cook", "cook dinner", "make dinner" -> menu(owner, false);
            case "не расстраивайся", "ничего страшного", "все хорошо", "утешить", "it's okay", "comfort" -> {
                return reply(owner, pending, "comfort", false);
            }
            case "все сгорело", "готовь внимательнее", "критиковать", "you burned it", "criticize" -> {
                return reply(owner, pending, "criticize", false);
            }
            default -> { return false; }
        }
        return true;
    }

    private void say(ServerPlayerEntity player, String intent, String key) {
        TetoDialogue.tell(player, key);
        teto.diary.exchange(intent, "talk.tetogotchi." + key, dish == null ? null : dish.result());
        teto.chatCooldown = Math.max(teto.chatCooldown, 180);
    }

    void menu(ServerPlayerEntity owner, boolean pair) {
        if (!teto.isOwner(owner) || owner.getEntityWorld() != teto.getEntityWorld() || !owner.isAlive() || owner.isSpectator()) return;
        if (pending != 0) { prompt(owner); return; }
        if (teto.age < nextRequest || busy() || !teto.sharedSafe(owner) || !teto.canSee(owner)
                || token == 0 && (teto.dialogue.occupied() || teto.isBusyWithAction() || teto.visualAction().isWork())) {
            TetoDialogue.tell(owner, "kitchen_busy");
            return;
        }
        boolean reminder = promised && promiseDelay >= 0;
        together = pair || promised || teto.getRandom().nextInt(3) == 0;
        var byStock = TetoRecipes.all(owner.getEntityWorld()).stream().collect(java.util.stream.Collectors.partitioningBy(
                d -> d.available(teto.tetoInventory())));
        choices = java.util.stream.Stream.concat(byStock.get(true).stream(), byStock.get(false).stream()).toList();
        if (choices.isEmpty()) { TetoDialogue.tell(owner, "kitchen_ingredients"); return; }
        nextRequest = teto.age + 15;
        page = 0;
        say(owner, "cook", reminder ? "meal_promise" : together ? "meal_invite" : "meal_solo");
        // A deferred promise still defaults to cooking together, but never opens another menu on its own.
        if (reminder) promiseDelay = -1;
        teto.setVisualAction(TetoAction.COOK_INVITE, 32);
        display(owner);
    }

    private int nonce() { return teto.getRandom().nextInt(Integer.MAX_VALUE - 1) + 1; }

    private void display(ServerPlayerEntity owner) {
        token = nonce();
        expires = 1200;
        int pages = (choices.size() + PAGE_SIZE - 1) / PAGE_SIZE;
        var title = Text.translatable(together ? "talk.tetogotchi.meal_pair" : "talk.tetogotchi.meal_one", page + 1, pages)
                .formatted(Formatting.GOLD).append(TetoDialogue.button(token, together ? "meal_alone" : "meal_join", teto.getId()));
        owner.sendMessage(title, false);
        for (int i = page * PAGE_SIZE; i < Math.min(choices.size(), (page + 1) * PAGE_SIZE); i++) {
            Dish entry = choices.get(i);
            boolean have = entry.available(teto.tetoInventory());
            String command = "/tetoreply " + token + " meal_" + i + " " + teto.getId();
            var label = Text.translatable(entry.pot() ? "talk.tetogotchi.meal_pot" : "talk.tetogotchi.meal_fire", entry.result().getName());
            if (entry.count() > 1) label.append(" ×" + entry.count());
            owner.sendMessage(label.styled(s -> s.withUnderline(true).withColor(have ? Formatting.AQUA : Formatting.GRAY)
                    .withHoverEvent(new HoverEvent.ShowText(entry.ingredients()))
                    .withClickEvent(new ClickEvent.RunCommand(command))), false);
        }
        var nav = Text.empty();
        if (page > 0) nav.append(TetoDialogue.button(token, "meal_prev", teto.getId()));
        if (page + 1 < pages) nav.append(TetoDialogue.button(token, "meal_next", teto.getId()));
        owner.sendMessage(nav.append(TetoDialogue.button(token, "meal_cancel", teto.getId())), false);
    }

    boolean choose(ServerPlayerEntity owner, int id, String answer) {
        if (token == 0 || token != id || !teto.isOwner(owner)) return false;
        if (answer.equals("meal_cancel")) {
            if (busy()) stop(owner, "qte_cancel");
            else cancel();
            return true;
        }
        if (busy() || choices.isEmpty() || !teto.sharedSafe(owner) || !teto.canSee(owner)) return false;
        if (answer.equals("meal_next") && (page + 1) * PAGE_SIZE < choices.size()) page++;
        else if (answer.equals("meal_prev") && page > 0) page--;
        else if (answer.equals(together ? "meal_alone" : "meal_join")) together = !together;
        else {
            if (!answer.matches("meal_[0-9]{1,4}")) return false;
            int index = Integer.parseInt(answer.substring(5));
            if (index >= choices.size() || index / PAGE_SIZE != page || teto.visualAction() != TetoAction.COOK_INVITE
                    && (teto.busyPose() || teto.visualAction().isWork())) return false;
            Dish selected = choices.get(index);
            if (!selected.available(teto.tetoInventory())) {
                owner.sendMessage(TetoDialogue.line("kitchen_ingredients").append(" ").append(selected.ingredients()), false);
                return true;
            }
            token = 0;
            choices = List.of();
            if (teto.visualAction() == TetoAction.COOK_INVITE) teto.clearVisualAction();
            start(owner, true, selected);
            return true;
        }
        display(owner);
        return true;
    }

    void request(ServerPlayerEntity owner, boolean manual) {
        if (teto.age < nextRequest || !teto.sharedSafe(owner) || busy()) return;
        nextRequest = teto.age + 45;
        if (pending != 0) { prompt(owner); return; }
        if (token != 0) { if (manual) display(owner); return; }
        if (teto.isBusyWithAction() || teto.visualAction().isWork() || teto.dialogue.occupied()) {
            if (manual) TetoDialogue.tell(owner, "kitchen_busy");
            return;
        }
        together = false;
        start(owner, manual, null);
    }

    private void start(ServerPlayerEntity owner, boolean manual, Dish selected) {
        var world = owner.getEntityWorld();
        var bag = teto.tetoInventory();
        List<Dish> recipes = selected == null ? TetoRecipes.all(world) : List.of(selected);
        var available = recipes.stream().filter(d -> manual || d.result().getDefaultStack().contains(DataComponentTypes.FOOD)
                && !Registries.ITEM.getId(d.result()).getPath().equals("dog_food")
                && !TetoCompat.isSweetFarmerDelight(d.result().getDefaultStack())).filter(d -> d.available(bag)).toList();
        Dish roast = available.stream().filter(d -> !d.pot()).findFirst().orElse(null);
        Dish soup = available.stream().filter(Dish::pot).findFirst().orElse(null);
        boolean foundPot = false, foundFire = false, cold = false, coldOven = false, wrongRecipe = false;
        BlockPos grill = null;
        Dish grillDish = null;
        for (BlockPos p : BlockPos.iterateOutwards(teto.getBlockPos(), 7, 3, 7)) {
            if (!world.isChunkLoaded(ChunkPos.toLong(p))) continue;
            var state = world.getBlockState(p);
            if (state.isAir()) continue;
            var block = state.getBlock();
            var id = Registries.BLOCK.getId(block);
            if (POT.equals(id)) {
                if (!heated(world, p, Kind.POT)) { cold = true; continue; }
                foundPot = true;
                if (soup != null) { station = p.toImmutable(); break; }
                continue;
            }
            boolean oven = furnace(block) || STOVE.equals(id);
            if (!heated(world, p, oven ? Kind.OVEN : Kind.FIRE) || furnace(block) && !burning(world, p)) {
                coldOven |= furnace(block) || STOVE.equals(id) && world.isAir(p.up());
                continue;
            }
            foundFire = true;
            if (roast == null || grill != null) continue;
            grillDish = oven ? available.stream().filter(d -> ovenRecipe(world, block, d)).findFirst().orElse(null) : roast;
            if (grillDish == null) { wrongRecipe = true; continue; }
            grill = p.toImmutable();
            if (soup == null) break;
        }
        boolean pot = station != null;
        if (!pot) station = grill;
        if (station == null) {
            String key = selected != null && selected.pot() ? cold ? "kitchen_cold" : "kitchen_pot"
                    : wrongRecipe ? "kitchen_oven_recipe" : coldOven && roast != null ? "kitchen_oven_cold"
                    : selected != null ? "kitchen_fire"
                    : foundPot ? "kitchen_ingredients" : cold ? "kitchen_cold" : foundFire ? "kitchen_grill"
                    : TetoCompat.hasFarmersDelight() ? "kitchen_pot" : "kitchen_fire";
            say(owner, manual ? "cook" : "hungry", key);
            teto.setVisualAction(TetoAction.CONCERN, 32);
            return;
        }
        stationBlock = world.getBlockState(station).getBlock();
        stationEntity = world.getBlockEntity(station);
        kind = pot ? Kind.POT : furnace(stationBlock) || STOVE.equals(Registries.BLOCK.getId(stationBlock)) ? Kind.OVEN : Kind.FIRE;
        dish = pot ? soup : grillDish;
        forOwner = manual;
        approach = cooking = hits = 0;
        teto.getNavigation().stop();
        if (together) {
            token = nonce(); // The only chat action left is cancellation, including while walking to the station.
            say(owner, "cook", pot ? "qte_pot" : kind == Kind.OVEN ? "qte_oven" : "qte_fire");
            owner.sendMessage(destination().formatted(Formatting.GOLD).append(TetoDialogue.button(token, "meal_cancel", teto.getId())), false);
        } else say(owner, manual ? "cook" : "hungry", pot ? "kitchen_stir" : kind == Kind.OVEN ? "kitchen_bake" : "kitchen_roast");
    }

    private MutableText destination() {
        return Text.translatable("screen.tetogotchi.cooking.station", stationBlock.getName(),
                station.getX(), station.getY(), station.getZ());
    }

    void tick(ServerPlayerEntity owner) {
        if (!busy() && token != 0 && (--expires <= 0 || !teto.sharedSafe(owner) || !teto.canSee(owner))) {
            cancel();
            return;
        }
        if (pending != 0 && --timeLeft <= 0) {
            pending = 0;
            teto.addEmotion(-2, 4, 0, 0);
            say(owner, "no_reply", "kitchen_quiet");
        }
        if (!busy()) {
            if (promised && promiseDelay > 0) promiseDelay--;
            if (promised && promiseDelay == 0 && !waiting() && teto.age >= nextRequest && teto.sharedSafe(owner)
                    && !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.dialogue.busy() && teto.canSee(owner)) {
                menu(owner, true);
                return;
            }
            if (!waiting() && teto.companionHunger() <= 10 && teto.age >= nextTry && teto.age % 100 == 0
                    && teto.mode() == TetoMode.FOLLOW && teto.sharedSafe(owner) && !teto.isBusyWithAction()
                    && !teto.visualAction().isWork() && !teto.dialogue.occupied()) {
                nextTry = teto.age + 1800;
                request(owner, false);
            }
            return;
        }
        var world = owner.getEntityWorld();
        if (!sameStation(world, false)) {
            stop(owner, kind == Kind.OVEN ? "kitchen_oven_stop" : together ? "qte_stop" : "kitchen_stop");
            return;
        }
        if (!valid(owner)) {
            stop(owner, together ? "qte_stop" : "kitchen_stop");
            return;
        }
        Vec3d center = Vec3d.ofCenter(station);
        boolean waitingForOwner = together && cooking == 0 && !inReach(world, owner);
        if (together && cooking == 0 && approach % 10 == 0) {
            if (waitingForOwner) owner.sendMessage(destination(), true);
            world.spawnParticles(owner, ParticleTypes.END_ROD, false, false, center.x, center.y + 0.7, center.z,
                    4, 0.13, 0.06, 0.13, 0.018);
        }
        if (!inReach(world, teto)) {
            if (cooking > 0 || ++approach > 150 || teto.mode() == TetoMode.STAY) {
                stop(owner, "kitchen_path");
            } else if (approach % 20 == 1) {
                var nav = teto.getNavigation();
                var path = nav.findPathTo(station, 1);
                if (path != null && path.reachesTarget()) nav.startMovingAlong(path, 1.0);
            }
            return;
        }
        teto.getNavigation().stop();
        teto.getLookControl().lookAt(center.x, center.y, center.z, 45, 35);
        boolean pot = kind == Kind.POT;
        int total = pot ? 100 : 80;
        if (together) {
            if (waitingForOwner) {
                if (++approach > 320) stop(owner, "qte_stop");
                else tendFire();
                return;
            }
            if (turn != null) {
                tendFire();
                long now = world.getTime();
                if (startedAt < 0) {
                    if (now - sentAt >= READY_TIMEOUT) stop(owner, "qte_cancel");
                } else if (now - startedAt >= CookingPayload.DURATION) resolve(owner, Outcome.TIMEOUT);
                return;
            }
            if (cooking == 0) {
                owner.sendMessage(Text.translatable("screen.tetogotchi.cooking." + (pot ? "hint_stir" : kind == Kind.OVEN ? "hint_damper" : "hint")), true);
                teto.showWork(TetoAction.PREPARE, FIRST_TURN + 2, new ItemStack(Items.WOODEN_AXE));
            }
            if (cooking == FIRST_TURN || cooking == SECOND_TURN) {
                openTurn(owner);
                return;
            }
            if (cooking == STIR) teto.showWork(action(), SECOND_TURN - STIR + 2, new ItemStack(pot ? Items.BOWL : Items.STICK));
            total = SERVE;
        } else if (cooking == 0) teto.showWork(action(), total, new ItemStack(pot ? Items.BOWL : Items.STICK));
        cooking++;
        if (cooking % 10 == 0) {
            world.spawnParticles(pot ? ParticleTypes.CLOUD : ParticleTypes.SMOKE, center.x, center.y + 0.4, center.z,
                    2, 0.09, 0.04, 0.09, 0.012);
            if (cooking % 30 == 0) teto.playSound(pot ? SoundEvents.BLOCK_LAVA_POP : kind == Kind.OVEN
                    ? SoundEvents.BLOCK_FURNACE_FIRE_CRACKLE : SoundEvents.BLOCK_CAMPFIRE_CRACKLE, 0.44F, 1.22F);
        }
        if (cooking >= total) finish(owner, world, center);
    }

    private void tendFire() {
        if (teto.visualAction() != TetoAction.TEND_FIRE || teto.actionTicks() <= 2)
            teto.showWork(TetoAction.TEND_FIRE, 40, new ItemStack(Items.STICK));
    }

    private TetoAction jointPose() {
        if (turn != null || cooking == 0) return TetoAction.TEND_FIRE;
        if (cooking <= FIRST_TURN) return TetoAction.PREPARE;
        if (cooking <= STIR) return switch (kind) {
            case FIRE -> TetoAction.QTE_TURN;
            case POT -> TetoAction.QTE_STIR;
            case OVEN -> TetoAction.QTE_DAMPER;
        };
        if (cooking <= SECOND_TURN) return action();
        return switch (kind) {
            case FIRE -> TetoAction.TASTE;
            case POT -> TetoAction.QTE_LADLE;
            case OVEN -> TetoAction.QTE_TRAY;
        };
    }

    private TetoAction action() { return kind == Kind.POT ? TetoAction.STIR : TetoAction.GRILL; }

    private boolean valid(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        if (!teto.sharedSafe(owner) || !dish.available(teto.tetoInventory())) return false;
        if (!together) return (forOwner || teto.companionHunger() <= 10) && (cooking == 0 || teto.visualAction() == action());
        if (owner.isDisconnected() || !teto.canSee(owner) || owner.isOnFire() || teto.isOnFire() || owner.hurtTime > 0 || teto.hurtTime > 0
                || owner.isUsingItem() || owner.currentScreenHandler != owner.playerScreenHandler || teto.solitude.active()
                || teto.pastimes.busy() || teto.longKiss.busy() || !TetoRecipes.all(world).contains(dish)) return false;
        return cooking == 0 ? !teto.busyPose() && (!teto.visualAction().isWork() || teto.visualAction() == TetoAction.TEND_FIRE)
                : teto.visualAction() == jointPose() && inReach(world, owner);
    }

    private void openTurn(ServerPlayerEntity owner) {
        if (!ServerPlayNetworking.canSend(owner, CookingPayload.ID) || !ServerPlayNetworking.canSend(owner, CookingPayload.Result.ID)) {
            stop(owner, "qte_cancel");
            return;
        }
        var random = ThreadLocalRandom.current();
        do {
            turn = new CookingPayload(teto.getId(), random.nextLong(), station, kind, hits + 1, random.nextInt(32, 52));
        } while (kind == Kind.OVEN && hits == 1 && turn.vent() == firstVent);
        if (hits == 0) firstVent = turn.vent();
        sentAt = owner.getEntityWorld().getTime();
        startedAt = -1;
        tendFire();
        ServerPlayNetworking.send(owner, turn);
    }

    public static boolean input(TetoEntity teto, ServerPlayerEntity owner, Input input) {
        return teto.getId() == input.entityId() && teto.isOwner(owner) && teto.kitchen.accept(owner, input);
    }

    private boolean accept(ServerPlayerEntity owner, Input input) {
        if (!together || turn == null || input.turnId() != turn.turnId() || !turn.station().equals(input.station())) return false;
        int position = input.position();
        long now = owner.getEntityWorld().getTime();
        if (position == Input.READY) {
            if (startedAt >= 0 || now - sentAt >= READY_TIMEOUT) return false;
        } else if (position != Input.CANCEL && (startedAt < 0 || !turn.clickable(position))) return false;
        if (!sameStation(owner.getEntityWorld(), true) || kind == Kind.OVEN && !ovenRecipe(owner.getEntityWorld(), stationBlock, dish)) {
            stop(owner, kind == Kind.OVEN ? "kitchen_oven_stop" : "qte_stop");
            return false;
        }
        if (!valid(owner) || !inReach(owner.getEntityWorld(), teto)) {
            stop(owner, "qte_stop");
            return false;
        }
        if (position == Input.CANCEL) {
            stop(owner, "qte_cancel");
            return true;
        }
        if (position == Input.READY) {
            // Both READY and the click travel in the same direction. Measure their separation on the server.
            startedAt = now;
            return true;
        }
        resolve(owner, turn.judge(now - startedAt, position));
        return true;
    }

    private void resolve(ServerPlayerEntity owner, Outcome outcome) {
        String action = turn.action();
        closeTurn(owner, outcome);
        Vec3d center = Vec3d.ofCenter(station);
        if (outcome != Outcome.HIT) {
            teto.bond.lose(1);
            teto.remember("spoiled");
            teto.addEmotion(-5, 6, 0, 0);
            teto.setVisualAction(TetoAction.DISMAY, 38);
            teto.playSound(SoundEvents.BLOCK_FIRE_EXTINGUISH, 0.52F, 1.25F);
            owner.getEntityWorld().spawnParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y + 0.6, center.z,
                    8, 0.16, 0.08, 0.16, 0.03);
            say(owner, "qte_miss", "qte_" + outcome.name().toLowerCase(java.util.Locale.ROOT));
            cancel();
            return;
        }
        hits++;
        cooking++;
        owner.swingHand(Hand.MAIN_HAND, true);
        var tool = switch (kind) {
            case FIRE -> hits == 1 ? Items.STICK : Items.BOWL;
            case POT -> hits == 1 ? Items.WOODEN_SHOVEL : Items.BOWL;
            case OVEN -> hits == 1 ? Items.LEVER : Items.HEAVY_WEIGHTED_PRESSURE_PLATE;
        };
        teto.showWork(jointPose(), hits == 1 ? 20 : 25, new ItemStack(tool));
        teto.playSound(switch (kind) {
            case FIRE -> hits == 1 ? SoundEvents.BLOCK_CAMPFIRE_CRACKLE : SoundEvents.ENTITY_ITEM_PICKUP;
            case POT -> hits == 1 ? SoundEvents.BLOCK_BUBBLE_COLUMN_BUBBLE_POP : SoundEvents.ITEM_BUCKET_FILL;
            case OVEN -> hits == 1 ? SoundEvents.BLOCK_IRON_TRAPDOOR_CLOSE : SoundEvents.BLOCK_IRON_TRAPDOOR_OPEN;
        }, 0.6F, 1.18F);
        owner.getEntityWorld().spawnParticles(ParticleTypes.HAPPY_VILLAGER, center.x, center.y + 0.65, center.z,
                5, 0.16, 0.07, 0.16, 0.025);
        say(owner, "qte_hit", "qte_" + action);
    }

    private void closeTurn(ServerPlayerEntity owner, Outcome outcome) {
        var result = new CookingPayload.Result(turn.turnId(), outcome);
        turn = null;
        if (!owner.isDisconnected() && ServerPlayNetworking.canSend(owner, CookingPayload.Result.ID))
            ServerPlayNetworking.send(owner, result);
    }

    private void stop(ServerPlayerEntity owner, String reason) {
        say(owner, "cook_stop", reason);
        cancel();
    }

    private void finish(ServerPlayerEntity owner, ServerWorld world, Vec3d center) {
        var bag = teto.tetoInventory();
        if (kind == Kind.OVEN && (!sameStation(world, true) || !ovenRecipe(world, stationBlock, dish))) {
            stop(owner, "kitchen_oven_stop");
            return;
        }
        boolean burned = !together && teto.getRandom().nextInt(100) < (teto.fatigue >= 65 ? 25 : 10);
        if (together && hits != 2 || !dish.consume(bag, owner, burned)) {
            stop(owner, "kitchen_stop");
            return;
        }
        teto.attention.cooked();
        teto.endWork();
        if (burned) {
            teto.remember("spoiled");
            var burnt = new ItemStack(Items.CHARCOAL);
            burnt.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("talk.tetogotchi.burnt", dish.result().getName()));
            owner.getInventory().offerOrDrop(burnt);
            teto.addEmotion(-14, 22, 0, 0);
            teto.setVisualAction(TetoAction.DISMAY, 54);
            teto.playSound(SoundEvents.BLOCK_FIRE_EXTINGUISH, 0.55F, 1.16F);
            world.spawnParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y + 0.5, center.z, 11, 0.2, 0.12, 0.2, 0.04);
            pending = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
            timeLeft = 1200;
            prompt(owner);
            teto.diary.exchange("burnt", "talk.tetogotchi.kitchen_burnt", dish.result());
        } else {
            if (forOwner) {
                owner.getInventory().offerOrDrop(new ItemStack(dish.result(), dish.count()));
                teto.showWork(TetoAction.OFFER, 24, new ItemStack(dish.result()));
            } else {
                var food = dish.result().getDefaultStack();
                teto.setCompanionHunger(teto.companionHunger() + food.get(DataComponentTypes.FOOD).nutrition());
                teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.72F, 1.11F);
                teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
                if (dish.count() > 1) owner.getInventory().offerOrDrop(bag.insertBackpack(new ItemStack(dish.result(), dish.count() - 1)));
                var remainder = food.get(DataComponentTypes.USE_REMAINDER);
                if (remainder != null) owner.getInventory().offerOrDrop(bag.insertBackpack(remainder.convertInto().copy()));
            }
            teto.addEmotion(10, -5, 0, 0);
            if (together) {
                teto.newYear.cooked(owner, dish.result());
                promised = false;
                teto.bond.gain(3);
                teto.care.affection();
                teto.noteAffection();
            }
            say(owner, forOwner ? "cook" : "hungry", together ? "meal_done" : forOwner ? "kitchen_serve" : "kitchen_ate");
        }
        // Serving the owner must not postpone the companion?s own meal.
        nextTry = teto.age + (forOwner && !burned ? 40 : 1200);
        resetJob();
    }

    private void prompt(ServerPlayerEntity owner) {
        owner.sendMessage(TetoDialogue.line("kitchen_burnt").append(TetoDialogue.button(pending, "comfort", teto.getId()))
                .append(TetoDialogue.button(pending, "criticize", teto.getId())), false);
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice, boolean click) {
        if (pending == 0 || pending != id || !teto.sharedSafe(owner) || !teto.canSee(owner)) return false;
        boolean kind = "comfort".equals(choice);
        if (!kind && !"criticize".equals(choice)) return false;
        pending = timeLeft = 0;
        if (click) owner.sendMessage(Text.translatable("chat.type.text", owner.getDisplayName(),
                Text.translatable("talk.tetogotchi." + choice + "_words")), false);
        if (kind) {
            teto.addEmotion(14, -19, -3, -3);
            promised = true;
            promiseDelay = REMINDER_DELAY;
            teto.remember("meal_promise");
        }
        else teto.addEmotion(-12, 14, 21, 13);
        teto.setVisualAction(kind ? TetoAction.NOD : TetoAction.DISMAY, 38);
        say(owner, choice, kind ? "kitchen_thanks" : "kitchen_hurt");
        return true;
    }

    void cancel() {
        if (busy() && teto.visualAction() == (together ? jointPose() : action())) teto.endWork();
        if (token != 0 && teto.visualAction() == TetoAction.COOK_INVITE) teto.clearVisualAction();
        if (turn != null && teto.getOwner() instanceof ServerPlayerEntity owner) closeTurn(owner, Outcome.CANCELLED);
        if (busy() && !teto.isEscapingFluid() && !teto.isFrightened()) teto.getNavigation().stop();
        resetJob();
    }

    private void resetJob() {
        token = hits = cooking = 0;
        choices = List.of();
        together = false;
        turn = null;
        station = null;
        stationBlock = null;
        stationEntity = null;
        kind = null;
        dish = null;
    }

    void write(WriteView out) {
        if (pending != 0) { out.putInt("MealChoice", pending); out.putInt("MealWait", timeLeft); }
        out.putBoolean("MealPromise", promised);
        out.putInt("MealPromiseDelay", promiseDelay);
        out.putInt("MealRetry", Math.max(0, nextTry - teto.age));
    }

    void read(ReadView in) {
        promised = in.getBoolean("MealPromise", false);
        int delay = in.getInt("MealPromiseDelay", REMINDER_DELAY);
        // Older saves used a 2400-tick repeat timer after showing the invitation.
        promiseDelay = delay >= 0 && delay <= REMINDER_DELAY ? delay : -1;
        resetJob();
        timeLeft = Math.clamp(in.getInt("MealWait", 0), 0, 1200);
        pending = timeLeft > 0 ? Math.max(0, in.getInt("MealChoice", 0)) : 0;
        nextTry = teto.age + Math.clamp(in.getInt("MealRetry", 0), 0, 1800);
    }
}
