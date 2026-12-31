package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;

/** Pure frame selection: no shared timer between companions or render passes. */
final class TetoBlink {
    private TetoBlink() { }

    static int frame(int id, float age, boolean asleep, boolean sleepy, TetoAction action, float progress) {
        if (asleep) return 2;
        // Keep the startled stare and the delayed response independent of the idle blink clock.
        if (action == TetoAction.REUNION_KISS) return ReunionKiss.eyelids(progress);
        if (action == TetoAction.RECEIVE_KISS) return 0;
        int expression = switch (action) {
            case KISS, FIREWORK_KISS -> hold(progress, 0.34F, 0.66F);
            case LONG_KISS -> hold(progress, 0.12F, 0.84F);
            case OUTBURST -> hold(progress, .13F, .21F);
            case BURN_FLINCH -> Math.max(hold(progress,.04F,.31F),hold(progress,.46F,.56F));
            case BURN_ACHE -> hold(progress,.28F,.48F);
            case BURN_WASH -> hold(progress,.13F,.29F);
            case DOOR_WARNING -> Math.min(1, hold(progress, .19F, .47F));
            case PUSH_BACK -> Math.min(1, hold(progress, .29F, .48F));
            case BREAKDOWN -> hold(progress, .21F, .76F);
            case PANIC_PUSH -> hold(progress, .23F, .58F);
            case TAKE_FLOWERS -> hold(progress, .59F, .71F);
            case HAPPY_TEARS -> Math.max(hold(progress, .16F, .28F), hold(progress, .49F, .70F));
            case MAKE_UP_HUG -> hold(progress, .20F, .83F);
            case MAKE_UP_KISS -> hold(progress, .17F, .84F);
            case HOME_WELCOME -> hold(progress, .34F, .45F);
            case SHARE_MEAL -> hold(progress, .67F, .76F);
            case TEND_FLOWER -> Math.min(1, hold(progress, .33F, .51F));
            case WINDOW_RAIN -> hold(progress, .61F, .73F);
            case DESK_NAP -> Math.max(Math.min(1, hold(progress, .09F, .88F)), hold(progress, .29F, .82F));
            case GOODNIGHT_CHEEK -> hold(progress, .42F, .59F);
            case GOODNIGHT_LIPS -> hold(progress, .33F, .68F);
            case BACK_HUG -> hold(progress, .36F, .78F);
            case FIX_HELMET -> Math.min(1, hold(progress, .49F, .62F));
            case FISH_CAST -> hold(progress, .33F, .4F);
            case FISH_WAIT -> Math.min(1, hold(progress, .26F, .38F));
            case FISH_REEL -> hold(progress, .44F, .55F);
            case FISH_MISS -> hold(progress, .39F, .64F);
            case LEAD_WAVE -> hold(progress, .56F, .62F);
            case PICNIC -> hold(progress, .47F, .62F);
            case PICK_SOUVENIR -> Math.min(1, hold(progress, .56F, .7F));
            case PICNIC_KISS -> hold(progress, .435F, .64F);
            case CONSOLE_HUG -> hold(progress, .24F, .81F);
            case LISTEN_CLOSE -> hold(progress, .67F, .73F);
            case GIVE_SPACE -> hold(progress, .19F, .27F);
            case SCARED -> hold(progress, .065F, .135F);
            case TOUCH_SHOULDER -> hold(progress, .68F, .76F);
            case SHELTER_CALL -> Math.min(1, hold(progress, .31F, .61F));
            case TEASE -> hold(progress, .47F, .56F);
            case SAY_SORRY -> hold(progress, .32F, .61F);
            case LOOK_AWAY -> hold(progress, .18F, .29F);
            case POUT -> Math.min(1, hold(progress, .3F, .73F));
            case BIRTHDAY_CAKE -> hold(progress, .47F, .58F);
            case TRIM_TREE -> hold(progress, .675F, .738F);
            case NEW_YEAR_GIFT -> hold(progress, .60F, .68F);
            case HUSHED_THOUGHT -> hold(progress, .57F, .68F);
            case FLINCH -> hold(progress, 0.02F, 0.66F);
            case CRY -> hold(progress, 0.1F, 0.77F);
            case RELIEVED, TASTE -> hold(progress, 0.33F, 0.58F);
            case GAMES_KISS -> hold(progress, 0.36F, 0.75F);
            case DANCE_KISS -> hold(progress, .342F, .735F);
            case SNEEZE -> hold(progress, .32F, .68F);
            case COUGH -> Math.max(hold(progress, .28F, .39F), hold(progress, .53F, .66F));
            case COOL_CLOTH, CHECK_FEVER, TUCK_IN -> hold(progress, .365F, .82F);
            case SIP_TEA -> hold(progress, .42F, .665F);
            case SHARE_COCOA -> hold(progress, .52F, .69F);
            case TRIP_KISS -> hold(progress, .41F, .7F);
            case BASHFUL -> hold(progress, .28F, .43F);
            case ANGRY -> hold(progress, .24F, .35F);
            case GAMES_YAWN -> hold(progress, 0.20F, 0.82F);
            case BOUQUET, DUET_FINISH, DANCE_BOW, BOO -> hold(progress, 0.37F, 0.61F);
            case HUG -> hold(progress, 0.43F, 0.72F);
            case PET -> hold(progress, 0.26F, 0.52F);
            case STRETCH -> hold(progress, 0.30F, 0.67F);
            default -> 0;
        };
        int cycle = (int) (age / 104);
        int seed = (id * 73471 + cycle * 7919) * 0x45d9f3b;
        seed ^= seed >>> 16;
        float t = age - cycle * 104 - 10 - ((seed >>> 16) % 53);
        if ((seed & 7) == 0 && t >= 9) t -= 9;
        if (sleepy) t *= 0.6F;
        if (t < 0 || t >= 4.5F) return expression;
        return Math.max(expression, t < 1 || t >= 3 ? 1 : 2);
    }

    private static int hold(float t, float from, float to) {
        if (t < from - 0.05F || t > to + 0.05F) return 0;
        return t < from || t > to ? 1 : 2;
    }
}
