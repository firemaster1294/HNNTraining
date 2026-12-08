package com.icemaster1294.hnntraining.wave;

public final class TrainingKeys {
    /** Persistent-data UUID on every arena mob: which fight session it belongs to. */
    public static final String SESSION = "hnntraining_session";
    /** Persistent-data list of {item, count} that replaces the mob's normal loot. */
    public static final String DROPS = "hnntraining_drops";
    /** Persistent-data long: BlockPos (asLong) of the pedestal at the centre of the arena the mob belongs to. */
    public static final String CENTER = "hnntraining_center";

    /** Persistent-data boolean: the mob fights in an aquatic arena (the arena reaches 2 blocks lower, into the water). */
    public static final String AQUATIC = "hnntraining_aquatic";
    /** Persistent-data int: how many more hits of this slime may spawn children. */
    /** Game time until which a passive mob waits before it starts moving towards the player. */
    /** The mob was picked to flank; FLANK_HIT: it has hit a player since its last flank; FLANK_FREE_UNTIL: game time until which it may leave the arena. */
    public static final String FLANKER = "hnntraining_flanker";
    public static final String FLANK_HIT = "hnntraining_flank_hit";
    public static final String FLANK_FREE_UNTIL = "hnntraining_flank_free_until";
    public static final String HOLD_UNTIL = "hnntraining_hold_until";

    /** Game time until which a freshly spawned slime child cannot be hurt by players. */
    public static final String NO_HIT_UNTIL = "hnntraining_no_hit_until";

    private TrainingKeys() {}
}
