package com.tetogotchi.entity;

public enum TetoAction {
    IDLE,
    PET,
    FEED,
    KISS,
    HUG,
    MELT,
    WEDDING,
    REST,
    ANGRY,
    WAVE, NOD, CONCERN, STRETCH, SHIVER, INSPECT,
    MINE, REAP, DIG, SOW, OFFER, PLACE,
    STIR, GRILL, SLAP, CHANGE, DANCE, SING, HOP, CROUCH, DISMAY, BOUQUET,
    DANCE_BOW, DANCE_SOLO, SING_LOW, DUET_LISTEN, DUET_FINISH, DUET_MISS,
    MIRROR_WAIT, MIRROR_WIN, MIRROR_MISS, RHYTHM_READY, BEAT_LEFT, BEAT_DOWN, BEAT_UP, BEAT_RIGHT,
    RHYTHM_CLAP, RHYTHM_WIN, RHYTHM_LOSS, GAMES_YAWN, LISTEN, RECOGNIZE, BOO, GAMES_KISS,
    LONG_KISS, COOK_INVITE, PREPARE, TEND_FIRE, TASTE, SHUT_DOOR, LOOK_AROUND,
    BLOATED, WORRIED, RELIEVED, WORK_BREAK, CUT, GUARDIAN, FLINCH, CRY, WRITE_DIARY,
    QTE_STIR, QTE_TURN, BASHFUL, FAREWELL_WAVE, TRIP_ASK, TRIP_POINT, TRIP_REMIND, TRIP_CHEER, TRIP_KISS,
    QTE_LADLE, QTE_DAMPER, QTE_TRAY, FAREWELL_TURN, FORGIVE, REUNION_KISS,
    OUTBURST, DOOR_WARNING, PUSH_BACK, BREAKDOWN, PANIC_PUSH, TAKE_FLOWERS, HAPPY_TEARS, MAKE_UP_HUG, MAKE_UP_KISS,
    HOME_WELCOME, SHARE_MEAL, TEND_FLOWER, WINDOW_RAIN, DESK_NAP, GOODNIGHT_CHEEK, GOODNIGHT_LIPS, BACK_HUG,
    FIX_HELMET, FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS, LEAD_WAVE, PICNIC, PICK_SOUVENIR, PICNIC_KISS,
    CONSOLE_HUG, LISTEN_CLOSE, GIVE_SPACE, SCARED, TOUCH_SHOULDER, SHELTER_CALL, TEASE, SAY_SORRY, LOOK_AWAY,
    POUT, HUSHED_THOUGHT, BIRTHDAY_CAKE, SKETCH,
    INVITE_DANCE, WALTZ, QUICK_STEP, SLOW_SWAY, UNDERARM_TURN,
    SNEEZE, COUGH, SIP_TEA, FEED_SPOON, TUCK_IN, COOL_CLOTH, CHECK_FEVER, DANCE_KISS, LIGHT_FIREWORKS,
    TRIM_TREE, NEW_YEAR_GIFT,
    SNOW_THROW, SNOW_TUMBLE, RINK_SHOVEL, RINK_POUR, SKATE_SOLO, SKATE_PAIR, LANTERN_WELCOME, PACK_LUNCH,
    SHARE_COCOA, RINK_BUILD, SNOW_SCOOP, SNOW_DODGE, SNOW_RUN_THROW,
    BURN_FLINCH, BURN_CRADLE, BURN_WASH, BURN_WRAP, BURN_WATCH, BURN_ACHE, RETCH, REFUSE_MEAL,
    BURN_REST, BURN_RISE, BURN_RETURN, BURN_CHEER, FIREWORK_KISS, LEND_COAT, RETURN_COAT, RECEIVE_KISS;

    public enum HandTask {
        PICK("pick", .34F, false), FOOD("food", .24F, false), PEN("pen", .44F, false),
        COOK("cook", .42F, false), TOOL("tool", .58F, false), GRIP("grip", .46F, false),
        CARRY("carry", .4F, true), CUP("cup", .36F, true), THROW("throw", .53F, false);

        final String key;
        public final float contact;
        public final boolean both;
        HandTask(String key, float contact, boolean both) { this.key = key; this.contact = contact; this.both = both; }
    }

    public HandTask handTask() {
        return switch (this) {
            case MINE -> HandTask.PICK;
            case FEED, TASTE, SHARE_MEAL, PICNIC -> HandTask.FOOD;
            case WRITE_DIARY, SKETCH -> HandTask.PEN;
            case STIR, GRILL, PREPARE, TEND_FIRE, QTE_STIR, QTE_TURN, QTE_LADLE, QTE_DAMPER -> HandTask.COOK;
            case DIG, REAP, RINK_SHOVEL, TEND_FLOWER, FISH_CAST, FISH_REEL, CUT -> HandTask.TOOL;
            case SOW, PLACE, OFFER, SHUT_DOOR, TAKE_FLOWERS, PICK_SOUVENIR, LANTERN_WELCOME, PACK_LUNCH -> HandTask.GRIP;
            case NEW_YEAR_GIFT, QTE_TRAY, RINK_POUR, RINK_BUILD, SNOW_SCOOP, TRIM_TREE -> HandTask.CARRY;
            case SHARE_COCOA, SIP_TEA -> HandTask.CUP;
            case SNOW_THROW, SNOW_RUN_THROW -> HandTask.THROW;
            default -> null;
        };
    }

    public boolean isWinterActivity() {
        return switch (this) {
            case SNOW_THROW, SNOW_TUMBLE, RINK_SHOVEL, RINK_POUR, SKATE_SOLO, SKATE_PAIR, LANTERN_WELCOME, PACK_LUNCH,
                    SHARE_COCOA, RINK_BUILD, SNOW_SCOOP, SNOW_DODGE, SNOW_RUN_THROW -> true;
            default -> false;
        };
    }

    public boolean isRhythm() {
        return switch (this) {
            case RHYTHM_READY, BEAT_LEFT, BEAT_DOWN, BEAT_UP, BEAT_RIGHT, RHYTHM_CLAP, RHYTHM_WIN, RHYTHM_LOSS -> true;
            default -> false;
        };
    }

    public boolean isWork() {
        return switch (this) {
            case MINE, REAP, DIG, SOW, OFFER, PLACE, STIR, GRILL, PREPARE, TEND_FIRE, TASTE, WRITE_DIARY, SKETCH,
                    QTE_STIR, QTE_TURN, QTE_LADLE, QTE_DAMPER, QTE_TRAY -> true;
            default -> false;
        };
    }

    public boolean isGesture() {
        return switch (this) {
            case LONG_KISS, COOK_INVITE, SHUT_DOOR, LOOK_AROUND, BLOATED, WORRIED, RELIEVED, WORK_BREAK, CUT, GUARDIAN, FLINCH, CRY,
                    SLAP, CHANGE, DANCE, SING, HOP, CROUCH, DISMAY, BOUQUET,
                    BASHFUL, RECEIVE_KISS, FAREWELL_WAVE, FAREWELL_TURN, FORGIVE, REUNION_KISS,
                    OUTBURST, DOOR_WARNING, PUSH_BACK, BREAKDOWN, PANIC_PUSH, TAKE_FLOWERS, HAPPY_TEARS, MAKE_UP_HUG, MAKE_UP_KISS,
                    TRIP_ASK, TRIP_POINT, TRIP_REMIND, TRIP_CHEER, TRIP_KISS,
                    DANCE_BOW, DANCE_SOLO, SING_LOW, DUET_LISTEN, DUET_FINISH, DUET_MISS,
                    MIRROR_WAIT, MIRROR_WIN, MIRROR_MISS, RHYTHM_READY, BEAT_LEFT, BEAT_DOWN, BEAT_UP,
                    BEAT_RIGHT, RHYTHM_CLAP, RHYTHM_WIN, RHYTHM_LOSS, GAMES_YAWN, GAMES_KISS, DANCE_KISS, FIREWORK_KISS -> true;
            default -> isWork() || isAmbient() || isDailyGesture() || isWinterActivity();
        };
    }

    public boolean isPairDance() {
        return this == WALTZ || this == QUICK_STEP || this == SLOW_SWAY || this == UNDERARM_TURN || this == DANCE_KISS;
    }

    public boolean isFinalKiss() { return this == GAMES_KISS || this == DANCE_KISS || this == FIREWORK_KISS; }

    public boolean isKissing() {
        return switch (this) {
            case KISS, RECEIVE_KISS, LONG_KISS, TRIP_KISS, REUNION_KISS, MAKE_UP_KISS, PICNIC_KISS, GOODNIGHT_CHEEK,
                    GOODNIGHT_LIPS, WEDDING -> true;
            default -> isFinalKiss();
        };
    }

    public boolean isNursing() {
        return this == SIP_TEA || this == FEED_SPOON || this == TUCK_IN || this == COOL_CLOTH || this == CHECK_FEVER;
    }

    public boolean isDailyGesture() {
        return switch (this) {
            case BURN_FLINCH, BURN_CRADLE, BURN_WASH, BURN_WRAP, BURN_WATCH, BURN_ACHE, RETCH, REFUSE_MEAL -> true;
            case BURN_REST, BURN_RISE, BURN_RETURN, BURN_CHEER, LEND_COAT, RETURN_COAT -> true;
            case INVITE_DANCE, WALTZ, QUICK_STEP, SLOW_SWAY, UNDERARM_TURN, LIGHT_FIREWORKS, TRIM_TREE, NEW_YEAR_GIFT -> true;
            case SNEEZE, COUGH, SIP_TEA, FEED_SPOON, TUCK_IN, COOL_CLOTH, CHECK_FEVER -> true;
            case HOME_WELCOME, SHARE_MEAL, TEND_FLOWER, WINDOW_RAIN, DESK_NAP, GOODNIGHT_CHEEK, GOODNIGHT_LIPS,
                    BACK_HUG, FIX_HELMET, FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS, LEAD_WAVE, PICNIC,
                    PICK_SOUVENIR, PICNIC_KISS, CONSOLE_HUG, LISTEN_CLOSE, GIVE_SPACE, SCARED, TOUCH_SHOULDER,
                    SHELTER_CALL, TEASE, SAY_SORRY, LOOK_AWAY, POUT, HUSHED_THOUGHT, BIRTHDAY_CAKE -> true;
            default -> false;
        };
    }

    public boolean isAmbient() {
        return switch (this) {
            case WAVE, NOD, CONCERN, STRETCH, SHIVER, INSPECT, LISTEN, RECOGNIZE, BOO -> true;
            default -> false;
        };
    }

    /** Shared by the server cue and the client facial pose. */
    public float contact() {
        return switch (this) {
            case KISS -> 0.44F;
            case RECEIVE_KISS -> .32F;
            case LEND_COAT -> .6F;
            case RETURN_COAT -> .4F;
            case LONG_KISS -> 0.16F;
            case GAMES_KISS, FIREWORK_KISS -> 0.52F;
            case DANCE_KISS -> .45F;
            case TRIP_KISS -> 0.55F;
            case REUNION_KISS -> 24F / 104;
            case PUSH_BACK -> 8.0F / 22;
            case PANIC_PUSH -> 7.0F / 18;
            case MAKE_UP_HUG -> 22.0F / 110;
            case MAKE_UP_KISS -> 20.0F / 100;
            case SHARE_MEAL -> .44F;
            case BIRTHDAY_CAKE -> 30F / 56;
            case TRIM_TREE -> 35F / 64;
            case NEW_YEAR_GIFT -> 32F / 64;
            case TEND_FLOWER, FIX_HELMET -> .42F;
            case GOODNIGHT_CHEEK -> .48F;
            case PICNIC_KISS -> 20F / 42;
            case GOODNIGHT_LIPS, TOUCH_SHOULDER -> .38F;
            case BACK_HUG -> .32F;
            case FISH_CAST -> 14F / 30;
            case FISH_REEL -> 16F / 32;
            case PICK_SOUVENIR -> .46F;
            case CONSOLE_HUG -> 22F / 110;
            case HUG -> 0.42F;
            case PET -> 0.28F;
            default -> 0.0F;
        };
    }

    private static final TetoAction[] ACTIONS = values();

    public static TetoAction byOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= ACTIONS.length) {
            return IDLE;
        }
        return ACTIONS[ordinal];
    }
}
