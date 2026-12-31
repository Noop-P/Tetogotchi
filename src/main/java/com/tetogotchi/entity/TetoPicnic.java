package com.tetogotchi.entity;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** A walk with a moving rendezvous. Only the current stop is ever disclosed. */
final class TetoPicnic {
    private enum Stage { IDLE, SEARCH, LEAD, SEAT, EAT, GIFT, CLOSE, KISS, EXIT }
    private final TetoEntity teto;
    private final TetoOuting outing;
    private Stage stage = Stage.IDLE;
    private TetoPicnicSite search;
    private Path path;
    private BlockPos destination;
    private int left, waiting, stalled, lastNode, duration;

    TetoPicnic(TetoEntity teto, TetoOuting outing) {
        this.teto = teto;
        this.outing = outing;
    }

    boolean leading() { return stage == Stage.LEAD; }
    boolean served() { return stage == Stage.GIFT || stage == Stage.CLOSE || stage == Stage.KISS || stage == Stage.EXIT; }

    private static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.areItemsAndComponentsEqual(stack, stack.getItem().getDefaultStack());
    }

    private static boolean food(ItemStack s) {
        return plain(s) && s.contains(DataComponentTypes.FOOD) && (s.isOf(Items.BREAD) || s.isOf(Items.BAKED_POTATO)
                || s.isOf(Items.APPLE) || s.isOf(Items.CARROT) || s.isOf(Items.COOKED_COD) || s.isOf(Items.COOKED_SALMON)
                || s.isOf(Items.COOKED_BEEF) || s.isOf(Items.COOKED_CHICKEN) || s.isOf(Items.COOKED_MUTTON)
                || s.isOf(Items.COOKED_PORKCHOP) || s.isOf(Items.COOKED_RABBIT));
    }

    private static boolean keepsake(ItemStack s) {
        return plain(s) && (s.isOf(Items.PAPER) || s.isOf(Items.PINK_PETALS)
                || s.isIn(ItemTags.SMALL_FLOWERS) && !s.isOf(Items.WITHER_ROSE));
    }

    static boolean supplied(TetoEntity teto) {
        int portions = 0;
        boolean gift = false;
        for (int i = TetoInventory.BACKPACK_START; i < TetoInventory.SIZE; i++) {
            ItemStack stack = teto.inventory.getStack(i);
            if (food(stack)) portions += stack.getCount();
            else if (keepsake(stack)) gift = true;
            if (gift && portions >= 2) return true;
        }
        return false;
    }

    /** Both portions have already been debited from the backpack. A full player can keep theirs. */
    static void serve(TetoEntity teto, ServerPlayerEntity owner, ItemStack hers, ItemStack theirs) {
        teto.setCompanionHunger(teto.companionHunger() + hers.get(DataComponentTypes.FOOD).nutrition());
        if (owner.getHungerManager().isNotFull()) owner.getHungerManager().eat(theirs.get(DataComponentTypes.FOOD));
        else owner.getInventory().offerOrDrop(theirs);
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.7F, 1.1F);
        teto.addEmotion(8, -4, 0, 0);
        teto.noteAffection();
    }

    void begin(ServerPlayerEntity owner) {
        if (!supplied(teto)) { outing.finish(owner, "basket"); return; }
        teto.getNavigation().stop();
        stage = Stage.SEARCH;
        duration = 3600;
        teto.setVisualAction(TetoAction.LOOK_AROUND, 48);
        outing.say(owner, "scout");
    }

    void meet(ServerPlayerEntity owner) {
        if (leading()) stopAndWait(owner, false);
        BlockPos here = teto.getBlockPos();
        if (here.equals(destination) || teto.canSee(owner) && teto.squaredDistanceTo(owner) <= 16) outing.say(owner, "here");
        else outing.say(owner, "meet", here.getX(), here.getY(), here.getZ());
    }

    private void stopAndWait(ServerPlayerEntity owner, boolean announce) {
        teto.getNavigation().stop();
        if (waiting++ == 0) {
            teto.setVisualAction(TetoAction.LEAD_WAVE, 36);
            if (announce) outing.say(owner, "wait");
        }
        teto.getLookControl().lookAt(owner, 45, 25);
        if (waiting > 1200) outing.postpone(owner, "lost");
    }

    private void lead(ServerPlayerEntity owner) {
        ServerWorld world = owner.getEntityWorld();
        double d = teto.squaredDistanceTo(owner);
        if (d > (waiting > 0 ? 16 : 36) || !teto.canSee(owner)) { stopAndWait(owner, true); return; }
        waiting = 0;
        if (destination.isWithinDistance(teto.getEntityPos(), 1.45)) {
            teto.getNavigation().stop();
            if (!TetoPicnicSite.scenic(world, destination)) { outing.postpone(owner, "changed"); return; }
            stage = Stage.SEAT;
            left = 600;
            teto.setVisualAction(TetoAction.LEAD_WAVE, 36);
            outing.say(owner, TetoPicnicSite.cherry(world, destination) ? "grove" : "meadow");
            return;
        }
        int node = path.getCurrentNodeIndex();
        if (node != lastNode) { stalled = 0; lastNode = node; }
        if (node >= path.getLength() || ++stalled > 100 || !path.getNodePos(node).isWithinDistance(teto.getEntityPos(), 3.5)) {
            outing.postpone(owner, "changed");
            return;
        }
        for (int i = node; i < Math.min(path.getLength(), node + 3); i++) {
            if (!TetoPicnicSite.safe(world, path.getNodePos(i))) { outing.postpone(owner, "changed"); return; }
        }
        var nav = teto.getNavigation();
        double pace = d > 16 ? 0.58 : d > 9 ? 0.79 : owner.isSprinting() ? 1.15 : 0.97;
        if (nav.getCurrentPath() != path && !nav.startMovingAlong(path, pace)) { outing.postpone(owner, "changed"); return; }
        nav.setSpeed(pace);
        var ahead = path.getNodePos(node).toCenterPos();
        teto.getLookControl().lookAt(ahead.x, ahead.y + 0.8, ahead.z, 30, 15);
    }

    void tick(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        if (stage == Stage.IDLE || --duration <= 0) { outing.postpone(owner, "lost"); return; }
        if (stage == Stage.SEARCH) {
            if (search == null) search = new TetoPicnicSite(teto.getBlockPos(), destination);
            if (!search.step(world)) return;
            path = search.route();
            search = null;
            if (path == null) { outing.postpone(owner, "no_path"); return; }
            destination = path.getTarget();
            stage = Stage.LEAD;
            teto.setVisualAction(TetoAction.LEAD_WAVE, 32);
            outing.say(owner, "follow");
            return;
        }
        if (destination == null || !world.isChunkLoaded(destination) || !TetoPicnicSite.safe(world, destination)
                || teto.age % 10 == 0 && TetoOuting.danger(world, destination)) {
            outing.postpone(owner, "changed");
            return;
        }
        if (leading()) { lead(owner); return; }
        if (!destination.isWithinDistance(teto.getEntityPos(), 3) || !TetoPicnicSite.safe(world, teto.getBlockPos())) {
            outing.postpone(owner, "changed");
            return;
        }
        teto.getLookControl().lookAt(owner, 45, 25);
        boolean seated = teto.canSee(owner) && owner.isOnGround() && teto.isOnGround()
                && teto.squaredDistanceTo(owner) < 9 && TetoPicnicSite.safe(world, owner.getBlockPos());
        switch (stage) {
            case SEAT -> {
                if (--left <= 0) { outing.postpone(owner, "lost"); return; }
                if (!seated) return;
                if (!supplied(teto)) { outing.finish(owner, "basket"); return; }
                stage = Stage.EAT;
                left = 88;
                teto.showWork(TetoAction.PICNIC, left, teto.inventory.findBackpack(TetoPicnic::food));
            }
            case EAT -> {
                if (!seated) { stage = Stage.SEAT; left = 400; teto.clearVisualAction(); return; }
                if (!supplied(teto)) { outing.finish(owner, "basket"); return; }
                if (teto.visualAction() != TetoAction.PICNIC)
                    teto.showWork(TetoAction.PICNIC, left, teto.inventory.findBackpack(TetoPicnic::food));
                if (--left > 0) return;
                if (outing.dangerNow(owner)) { outing.postpone(owner, "unsafe"); return; }
                // Re-read both stacks at contact; the two portions may share a single slot.
                ItemStack hers = teto.inventory.findBackpack(TetoPicnic::food).split(1);
                ItemStack theirs = teto.inventory.findBackpack(TetoPicnic::food).split(1);
                teto.inventory.markDirty();
                serve(teto, owner, hers, theirs);
                teto.diary.note("outing_picnic");
                stage = Stage.GIFT;
                left = Math.round(44 * TetoAction.PICK_SOUVENIR.contact());
                teto.showWork(TetoAction.PICK_SOUVENIR, 44, teto.inventory.findBackpack(TetoPicnic::keepsake));
            }
            case GIFT -> {
                ItemStack material = teto.inventory.findBackpack(TetoPicnic::keepsake);
                if (material.isEmpty()) { outing.finish(owner, "missing_gift"); return; }
                if (!seated) return;
                if (teto.visualAction() != TetoAction.PICK_SOUVENIR) teto.showWork(TetoAction.PICK_SOUVENIR, left, material);
                if (--left > 0) return;
                if (outing.dangerNow(owner)) { outing.finish(owner, "unsafe"); return; }
                ItemStack gift = material.split(1);
                teto.inventory.markDirty();
                String key = TetoPicnicSite.cherry(world, destination) ? "grove" : "meadow";
                gift.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("item.tetogotchi.outing_" + key));
                owner.getInventory().offerOrDrop(gift);
                teto.diary.note("outing_" + key);
                outing.say(owner, "gift");
                stage = Stage.CLOSE;
                left = 400;
            }
            case CLOSE -> {
                if (--left <= 0) { outing.finish(owner, "good_day"); return; }
                if (!seated || teto.squaredDistanceTo(owner) > 3.24 || teto.visualAction() == TetoAction.PICK_SOUVENIR) return;
                teto.romance.faceHugPartner(owner);
                stage = Stage.KISS;
                left = 20;
                teto.setVisualAction(TetoAction.PICNIC_KISS, 42);
            }
            case KISS -> {
                if (!seated || teto.squaredDistanceTo(owner) > 3.24 || !teto.dialogue.canKiss()) {
                    teto.clearVisualAction();
                    stage = Stage.CLOSE;
                    left = 160;
                    return;
                }
                teto.romance.faceHugPartner(owner);
                if (teto.visualAction() != TetoAction.PICNIC_KISS) teto.setVisualAction(TetoAction.PICNIC_KISS, left + 22);
                if (--left > 0) return;
                if (outing.dangerNow(owner)) {
                    outing.finish(owner, "unsafe");
                    return;
                }
                teto.romance.creditTrip(owner);
                teto.personality.experience("adventure");
                teto.diary.note("outing_kiss");
                stage = Stage.EXIT;
                left = 22;
            }
            case EXIT -> { if (--left <= 0) outing.finish(owner, "good_day"); }
            default -> outing.finish(owner, "changed");
        }
    }

    void reset() {
        if (leading() && path != null && teto.getNavigation().getCurrentPath() == path) teto.getNavigation().stop();
        switch (teto.visualAction()) {
            case LEAD_WAVE, PICNIC, PICK_SOUVENIR, PICNIC_KISS -> teto.clearVisualAction();
            case LOOK_AROUND -> { if (stage == Stage.SEARCH) teto.clearVisualAction(); }
            default -> { }
        }
        search = null;
        path = null;
        destination = null;
        stage = Stage.IDLE;
        waiting = stalled = lastNode = left = duration = 0;
    }

    void write(WriteView out) {
        out.putString("PicnicStage", stage.name());
        out.putInt("PicnicLeft", left);
        out.putInt("PicnicDuration", duration);
        if (destination != null) out.putLong("PicnicPlace", destination.asLong());
    }

    void read(ReadView in) {
        stage = TetoOuting.readEnum(in, "PicnicStage", Stage.IDLE);
        left = Math.clamp(in.getInt("PicnicLeft", 0), 0, 600);
        duration = Math.clamp(in.getInt("PicnicDuration", 0), 0, 3600);
        destination = in.getOptionalLong("PicnicPlace").map(BlockPos::fromLong).orElse(null);
        if (leading()) stage = Stage.SEARCH; // rebuild a fresh, validated route to the agreed place
    }
}
