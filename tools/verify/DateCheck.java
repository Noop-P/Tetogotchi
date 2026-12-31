package com.tetogotchi.entity;

import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.entity.EntityType;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.world.World;

public final class DateCheck {
    private static void expect(boolean condition, String scenario) {
        if (!condition) throw new AssertionError("Date: " + scenario);
    }

    public static void run() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var place = GlobalPos.create(World.OVERWORLD, new BlockPos(-35, 63, 98));
        var seed = NbtWriteView.create(ErrorReporter.EMPTY);
        seed.put("TetoFirstDate", GlobalPos.CODEC, place);
        seed.putInt("TetoKissCooldown", 173);
        var restored = new TetoEntity(EntityType.WOLF, null);
        restored.readRespawnData(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, seed.getNbt()));
        var saved = NbtWriteView.create(ErrorReporter.EMPTY);
        restored.writeRespawnData(saved);
        expect(seed.getNbt().get("TetoFirstDate").equals(saved.getNbt().get("TetoFirstDate")), "lost first place on respawn");
        expect(restored.kissCooldown == 173 && saved.getNbt().getInt("TetoKissCooldown", 0) == 173, "kiss cooldown lost");
        expect(!Conversation.Topic.DATE.available(10, 4) && !Conversation.Topic.DATE.available(9, 5)
                && Conversation.Topic.DATE.available(10, 5), "date levels");
        var date = new TetoDate();
        var nearby = GlobalPos.create(World.OVERWORLD, place.pos().east(10));
        var far = GlobalPos.create(World.OVERWORLD, place.pos().east(50));
        var other = GlobalPos.create(World.NETHER, place.pos());
        expect(date.invite(place, true).equals("date"), "no return before first acceptance");
        date.dismiss();
        expect(date.invite(nearby, true).equals("date"), "declining stored a place");
        expect(date.accept(place), "first acceptance");
        date.cancel();
        expect(date.invite(far, true).equals("date"), "return too far away");
        expect(date.accept(far), "later date");
        date.cancel();
        expect(date.invite(other, true).equals("date"), "return in wrong dimension");
        date.dismiss();
        expect(date.invite(nearby, false).equals("date"), "ordinary date near memory");
        expect(date.invite(nearby, true).equals("date"), "ordinary reminder changed");
        date.dismiss();
        expect(date.invite(nearby, true).equals("date_return"), "first date was overwritten");
        var pending = NbtWriteView.create(ErrorReporter.EMPTY);
        date.write(pending);
        date = new TetoDate();
        date.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, pending.getNbt()));
        expect(date.invite(nearby, false).equals("date_return"), "reminder rerolled after reload");
        expect(!date.accept(other), "accepted return across dimensions");
        expect(!date.accept(place), "stale consent");
        date.invite(nearby, true);
        expect(date.accept(nearby), "return accepted");
        for (int i = 0; i < 30; i++) {
            expect(date.step(nearby, 1, true, true) == TetoDate.Moment.WAIT, "sat before returning");
            expect(date.step(place, 1, true, false) == TetoDate.Moment.WAIT, "sat before settling");
        }
        int sits = 0, sunsets = 0, turns = 0, kisses = 0;
        for (int i = 0; i < 240; i++) {
            switch (date.step(place, 1, true, true)) {
                case SIT -> sits++;
                case SUNSET -> sunsets++;
                case TURN -> turns++;
                case KISS -> {
                    expect(sits == 1 && sunsets >= 60 && turns >= 10, "kiss skipped the quiet moment");
                    expect(date.active(), "cannot interrupt kiss animation");
                    kisses++;
                }
                default -> { }
            }
        }
        expect(kisses == 1 && !date.active(), "expected one kiss, then idle");
        date.invite(place, false);
        expect(date.accept(place), "fresh date before danger");
        for (int i = 0; i < 150; i++) {
            if (date.step(place, 1, true, true) == TetoDate.Moment.KISS) break;
        }
        expect(date.active() && date.step(place, 1, false, true) == TetoDate.Moment.END && !date.active(), "danger during kiss");
        for (boolean safe : new boolean[]{true, false}) {
            date.invite(place, false);
            expect(date.accept(place), "fresh invitation");
            for (int i = 0; i < 55; i++) date.step(place, 1, true, true);
            expect(date.step(place, safe ? 12 : 1, safe, true) == TetoDate.Moment.END, "separation or danger");
            expect(!date.active(), "dangling date");
        }
        date.invite(place, false);
        expect(date.accept(place), "timeout invitation");
        for (int i = 0; i < 600; i++) date.step(place, 36, true, false);
        expect(!date.active(), "waiting indefinitely");
        System.out.println("DateCheck: first place, respawn, refusal, reminders, guided return, quiet sunset, one kiss, cancellation and timeout OK");
    }
}
