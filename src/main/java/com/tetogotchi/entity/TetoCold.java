package com.tetogotchi.entity;

import com.tetogotchi.registry.TetogotchiItems;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.block.Blocks;
import net.minecraft.util.DyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

final class TetoCold {
    private final TetoEntity teto;
    private final ColdProgress state = new ColdProgress();
    private int wet, announced, cooldown;
    private boolean hiding, requestedRest, gratitude;
    private int blanket, nextCough, nextCheck;

    private void appearance() {
        teto.getDataTracker().set(TetoEntity.COLD_APPEARANCE, state.sick() ? 1 + 2 * blanket : 0);
    }

    TetoCold(TetoEntity teto) { this.teto = teto; }
    boolean resting() { return state.sick() && (requestedRest || state.stage() == 2 || state.stage() == 3); }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (!state.sick() || !teto.isOwner(owner) || owner.getEntityWorld()!=teto.getEntityWorld()
                || owner.squaredDistanceTo(teto)>144 || !teto.canSee(owner) || teto.isFrightened()
                || teto.nearbyHostiles()>0 || teto.solitude.active() || teto.isOffended()) return false;
        if (text.equals("проверить температуру") || text.equals("check temperature")) return temperature(owner);
        if (teto.isSleeping()) return false;
        if (!text.equals("иди отдыхай") && !text.equals("отдохни") && !text.equals("go rest") && !text.equals("get some rest")) return false;
        if (requestedRest) return true;
        requestedRest=true;
        hiding=false;
        say(owner,"accept_rest");
        return true;
    }

    private void recover(int ticks) {
        boolean cared=state.care()!=0;
        state.recover(ticks);
        if (!state.sick()) {
            gratitude |= cared;
            hiding=requestedRest=false;
            blanket=0;
            appearance();
        }
    }

    private static boolean fire(ServerWorld world, BlockPos pos) {
        for (var p : BlockPos.iterate(pos.add(-2,-1,-2), pos.add(2,1,2))) {
            if (!world.isChunkLoaded(p)) continue;
            var block = world.getBlockState(p);
            if (block.isOf(Blocks.FIRE) || block.isOf(Blocks.SOUL_FIRE)
                    || (block.isOf(Blocks.CAMPFIRE) || block.isOf(Blocks.SOUL_CAMPFIRE)
                    || block.isOf(Blocks.FURNACE) || block.isOf(Blocks.SMOKER)) && block.get(Properties.LIT)) return true;
        }
        return false;
    }

    private int weather(ServerWorld world) {
        var pos = teto.getBlockPos();
        var head = pos.up();
        boolean open = world.isSkyVisible(head);
        var precipitation = world.getBiome(head).value().getPrecipitation(head, world.getSeaLevel());
        boolean snowy = precipitation == Biome.Precipitation.SNOW;
        boolean falling = open && world.isRaining() && precipitation != Biome.Precipitation.NONE;
        boolean swimming = teto.isTouchingWater();
        wet = swimming || falling && !snowy ? 600 : Math.max(0,wet-20);
        if (swimming) return snowy ? 6 : 0;
        if ((state.exposure() > 0 || wet > 0 || falling || snowy) && fire(world,pos)) {
            wet = 0;
            return -8;
        }
        if (!open) return -3;
        if (falling) return snowy ? 3 : 2;
        if (wet > 0 || snowy && world.isNight()) return 1;
        return -1;
    }

    private void shelter(ServerWorld world) {
        if (teto.mode() != TetoMode.FOLLOW || teto.isCalled() || !teto.getNavigation().isIdle()
                || !world.isSkyVisible(teto.getBlockPos().up())) return;
        int attempts = 0;
        for (var pos : BlockPos.iterateOutwards(teto.getBlockPos(),6,2,6)) {
            if (!world.isChunkLoaded(pos) || world.isSkyVisible(pos.up()) || !world.isAir(pos) || !world.isAir(pos.up())
                    || !world.getBlockState(pos.down()).isOf(Blocks.GRASS_BLOCK) && !world.getBlockState(pos.down()).isOpaqueFullCube()) continue;
            var path = teto.getNavigation().findPathTo(pos.toImmutable(),0);
            if (path != null && path.reachesTarget() && teto.getNavigation().startMovingAlong(path,1)) return;
            if (++attempts == 3) return;
        }
    }

    void tick(ServerPlayerEntity owner) {
        if (teto.age % 20 != 0 || !(teto.getEntityWorld() instanceof ServerWorld world)) return;
        cooldown = Math.max(0,cooldown-20);
        if (state.sick()) recover(20);
        else {
            int rate=weather(world);
            state.sample(rate,state.exposure()+rate*20 >= ColdProgress.LIMIT ? 2+teto.getRandom().nextInt(2) : 2);
            if (state.sick()) {
                appearance();
                int trust=teto.progression.getLevel(com.tetogotchi.progression.SkillBranch.FRIENDSHIP);
                hiding=teto.getRandom().nextInt(12)>trust+3;
            }
        }
        if (teto.isSleeping() || teto.isOffended() || teto.isFrightened() || teto.isEscapingFluid() || teto.hasPassengers()
                || teto.hasVehicle() || teto.isBusyWithAction() || teto.visualAction().isWork() || teto.nearbyHostiles() > 0
                || teto.dialogue.busy() || teto.solitude.active() || teto.solitude.celebrating() || teto.bond.leaving()) return;
        if (state.exposure() >= 2400 && teto.age % 100 == 0) shelter(world);
        if (owner.getEntityWorld() != world || owner.squaredDistanceTo(teto) > 144 || cooldown > 0) return;
        if (gratitude && !state.sick() && state.exposure()<1200) {
            gratitude=false;
            announced=0;
            teto.diary.note("cold_letter");
            say(owner,"letter");
            return;
        }
        if (hiding && state.elapsed()<600) return;
        hiding=false;
        int next = state.sick() ? state.stage()+2 : state.exposure() >= 2400 ? 2 : state.exposure() >= 1200 ? 1 : 0;
        if (next == announced) {
            if (resting() && teto.age>=nextCough && !teto.isCalled() && !teto.isBoosting()) {
                nextCough=teto.age+900+teto.getRandom().nextInt(900);
                teto.setVisualAction(TetoAction.COUGH,48);
                teto.audio.soft(TetoSound.BREATH);
            }
            return;
        }
        int last = announced;
        announced = next;
        if (next < last && next != 0) return;
        String line = switch (next) {
            case 1 -> "chilly";
            case 2 -> "roof";
            case 3 -> "sneeze";
            case 4 -> "ill";
            case 5 -> "rest";
            case 6 -> "better";
            default -> last > 2 ? "well" : "warm";
        };
        if (next==3) {
            teto.setVisualAction(TetoAction.SNEEZE,46);
            teto.audio.soft(TetoSound.SIGH);
        } else teto.setVisualAction(next >= 1 && next <= 4 ? TetoAction.SHIVER : next == 5 ? TetoAction.GAMES_YAWN : TetoAction.RELIEVED, 32);
        say(owner,line);
    }

    private void say(ServerPlayerEntity owner,String line) {
        String key = "cold_" + line;
        TetoDialogue.tell(owner,key);
        teto.remember(state.care()!=0 || line.equals("letter") ? "nursed" : "chill");
        teto.diary.exchange("chill", "talk.tetogotchi." + key);
        teto.dialogue.pause();
        cooldown = 400;
    }

    private boolean canHelp(ServerPlayerEntity owner) {
        return teto.isOwner(owner) && owner.isAlive() && !owner.isSpectator() && !owner.isSleeping()
                && owner.getEntityWorld()==teto.getEntityWorld() && owner.squaredDistanceTo(teto)<=5.76 && owner.canSee(teto)
                && !teto.isFrightened() && teto.nearbyHostiles()==0 && !teto.isOffended() && !teto.hasPassengers()
                && !teto.isBusyWithAction() && !teto.visualAction().isWork() && teto.dreamTicks()==0
                && !teto.isEscapingFluid() && !teto.isBoosting() && !teto.isOnFire() && !owner.isOnFire();
    }

    private boolean temperature(ServerPlayerEntity owner) {
        if (teto.age<nextCheck || owner.squaredDistanceTo(teto)>4 || !canHelp(owner)) return true;
        nextCheck=teto.age+140;
        if (!teto.isSleeping()) teto.romance.faceHugPartner(owner);
        teto.setVisualAction(TetoAction.CHECK_FEVER,60);
        say(owner,state.stage()==4 ? "cooler" : "fever");
        return true;
    }

    boolean offer(ServerPlayerEntity owner,ItemStack stack) {
        if (!state.sick()) return false;
        if (stack.isEmpty() && owner.isSneaking()) return temperature(owner);
        var id = Registries.ITEM.getId(stack.getItem());
        boolean soup = stack.isOf(Items.MUSHROOM_STEW) || stack.isOf(Items.RABBIT_STEW) || stack.isOf(Items.BEETROOT_SOUP)
                || id.getNamespace().equals("farmersdelight") && (id.getPath().endsWith("_soup") || id.getPath().endsWith("_stew"));
        boolean tea=stack.isOf(TetogotchiItems.HONEY_TEA), cocoa=stack.isOf(TetogotchiItems.HOT_CHOCOLATE);
        int kind = stack.isOf(Items.HONEY_BOTTLE) || tea || cocoa ? 0 : soup ? 1 : stack.isIn(ItemTags.WOOL) ? 2
                : stack.isOf(Items.WET_SPONGE) || stack.isOf(TetogotchiItems.COMPRESS) ? 3 : -1;
        if (kind < 0) return false;
        if (!canHelp(owner) || !ItemStack.areItemsAndComponentsEqual(stack,stack.getItem().getDefaultStack()) || !state.treat(kind)) return true;
        hiding=false;
        if (kind==2) {
            String color=id.getPath().replaceFirst("_wool$","");
            blanket=DyeColor.byId(color,DyeColor.WHITE).getIndex()+1;
            appearance();
        }
        if (!teto.isSleeping()) {
            teto.getNavigation().stop();
            teto.romance.faceHugPartner(owner);
        }
        teto.showWork(switch (kind) {
            case 0 -> TetoAction.SIP_TEA;
            case 1 -> TetoAction.FEED_SPOON;
            case 2 -> TetoAction.TUCK_IN;
            default -> TetoAction.COOL_CLOTH;
        },kind==1?78:60,stack);
        if (!owner.isCreative() && !stack.isOf(Items.WET_SPONGE)) {
            stack.decrement(1);
            if (kind < 2) owner.getInventory().offerOrDrop(new ItemStack(kind == 0 && !tea && !cocoa ? Items.GLASS_BOTTLE : Items.BOWL));
        }
        if (soup) teto.setCompanionHunger(teto.companionHunger()+4);
        teto.noteAffection();
        say(owner,switch (kind) {
            case 0 -> tea ? "tea" : cocoa ? "cocoa" : "thanks";
            case 1 -> "spoon";
            case 2 -> "blanket";
            default -> "cloth";
        });
        return true;
    }

    void slept(long skipped) { recover(Math.clamp(skipped,0,24000)); }
    void write(WriteView v) {
        v.putBoolean("ChillHiding",hiding);
        v.putInt("ChillBlanket",blanket);
        v.putBoolean("ChillRest",requestedRest);
        v.putBoolean("ChillThanks",gratitude);
        v.putInt("Chill",state.exposure());
        v.putInt("ChillAge",state.elapsed());
        v.putInt("ChillLength",state.duration());
        v.putInt("ChillCare",state.care());
        v.putInt("ChillWet",wet);
        v.putInt("ChillSeen",announced);
        v.putInt("ChillDelay",cooldown);
    }
    void read(ReadView v) {
        state.restore(v.getInt("Chill",0),v.getInt("ChillAge",0),v.getInt("ChillLength",0),v.getInt("ChillCare",0));
        hiding=state.sick() && v.getBoolean("ChillHiding",false);
        blanket=(state.care()&4)==0 ? 0 : Math.clamp(v.getInt("ChillBlanket",1),1,16);
        appearance();
        requestedRest=state.sick() && v.getBoolean("ChillRest",false);
        gratitude=v.getBoolean("ChillThanks",false);
        wet = Math.clamp(v.getInt("ChillWet",0),0,600);
        announced = Math.clamp(v.getInt("ChillSeen",0),0,6);
        cooldown = Math.clamp(v.getInt("ChillDelay",0),0,400);
    }
}
