package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import net.minecraft.block.BedBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/** Private goodnight and the shared pose use the same pair of bed heads. */
final class TetoBedtime {
    private final TetoEntity teto;
    private String last = "";
    private boolean spoken;
    private int nextBedHint;

    TetoBedtime(TetoEntity teto) { this.teto = teto; }

    void write(WriteView view) {
        view.putInt("TetoNextBedHint", nextBedHint);
        if (!last.isEmpty()) view.putString("TetoLastGoodnight", last);
        if (teto.bedSleep && spoken) view.putBoolean("TetoSaidGoodnight", true);
    }

    void read(ReadView view) {
        nextBedHint = Math.max(0, view.getInt("TetoNextBedHint", 0));
        last = view.getString("TetoLastGoodnight", "");
        spoken = teto.bedSleep && view.getBoolean("TetoSaidGoodnight", false);
    }

    void begin(BlockPos head) {
        spoken = false;
        if (!teto.isFrightened()) partner(head);
    }

    boolean spoken() { return spoken; }

    int partner(BlockPos head) {
        if (teto.autoSleeping || !teto.dream.paired() && (!teto.progression.isRomanceUnlocked() || teto.progression.getLevel(SkillBranch.ROMANCE) < 4)
                || !(teto.getOwner() instanceof ServerPlayerEntity owner) || owner.getEntityWorld() != teto.getEntityWorld()
                || !owner.isAlive() || owner.isSpectator() || teto.isOffended() || teto.isFrightened()) return 0;
        boolean asleep = owner.isSleeping();
        boolean speak = !spoken && !teto.dream.paired() && teto.getEntityWorld().isNight();
        if (!asleep && (!speak || !head.isWithinDistance(owner.getEntityPos(), 4) || !teto.canSee(owner))) return 0;
        var world = teto.getEntityWorld();
        var facing = world.getBlockState(head).get(BedBlock.FACING);
        var side = facing.rotateYClockwise();
        for (int sign : new int[]{1, -1}) {
            var other = head.offset(side, sign);
            if (asleep && !owner.getSleepingPosition().filter(other::equals).isPresent()) continue;
            if (!teto.rest.valid(other, !asleep) || world.getBlockState(other).get(BedBlock.FACING) != facing) continue;
            if (speak) {
                last = chooseLine();
                spoken = true;
                owner.sendMessage(Text.translatable("chat.tetogotchi.format", Text.translatable("chat.tetogotchi.bedtime." + last))
                        .formatted(Formatting.LIGHT_PURPLE), false);
                teto.diary.exchange("goodnight", "chat.tetogotchi.bedtime." + last);
            }
            return asleep ? owner.getId() : 0;
        }
        if (speak && asleep && teto.progression.isMarried() && teto.daysTogether >= nextBedHint
                && owner.getSleepingPosition().filter(other -> !other.equals(head) && head.getSquaredDistance(other) <= 64
                && teto.rest.valid(other, false)).isPresent() && teto.canSee(owner)) {
            spoken = true;
            nextBedHint = teto.daysTogether + 3;
            TetoDialogue.tell(owner, "beds_apart");
            teto.diary.exchange("goodnight", "talk.tetogotchi.beds_apart");
        }
        return 0;
    }

    private String chooseLine() {
        if (last.isEmpty()) return "first";
        String scene;
        if (teto.getHealth() < teto.getMaxHealth() / 2) scene = "hurt";
        else if (teto.getEntityWorld().isThundering()) scene = "thunder";
        else if (teto.fatigue >= 65) scene = "tired";
        else if (teto.sadness >= 40) scene = "sad";
        else if (teto.getEntityWorld().isRaining()) scene = "rain";
        else if (teto.shyness >= 45) scene = "shy";
        else if (teto.progression.isMarried() && teto.getRandom().nextBoolean()) scene = "married";
        else if (teto.joy >= 65 && teto.getRandom().nextBoolean()) scene = "happy";
        else scene = teto.getRandom().nextBoolean() ? "dream" : "close";
        int variant = teto.getRandom().nextInt(3);
        if (last.equals(scene + variant)) variant = (variant + 1 + teto.getRandom().nextInt(2)) % 3;
        return scene + variant;
    }
}
