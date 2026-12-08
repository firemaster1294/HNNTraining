package com.icemaster1294.hnntraining;

import net.minecraftforge.common.ForgeConfigSpec;

/** Common config (config/hnntraining-common.toml). Read on the server. */
public final class TrainingConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec CLIENT_SPEC;

    // [general]
    public static final ForgeConfigSpec.BooleanValue RESET_KILLS_ON_ABANDON;
    public static final ForgeConfigSpec.BooleanValue BLOCK_SIM_CHAMBER_UPGRADES;
    public static final ForgeConfigSpec.BooleanValue PLAYER_KILLS_ONLY;
    public static final ForgeConfigSpec.IntValue MIN_CHALLENGE_TIER;
    public static final ForgeConfigSpec.BooleanValue FAIL_ON_ANY_DEATH;
    public static final ForgeConfigSpec.BooleanValue ARENA_REQUIRED_TO_ATTACK;
    public static final ForgeConfigSpec.DoubleValue NON_PLAYER_DAMAGE_MODIFIER;
    // [simulatedMobs]
    public static final ForgeConfigSpec.BooleanValue MOB_OUTLINE;
    public static final ForgeConfigSpec.ConfigValue<String> MOB_OUTLINE_COLOR;
    public static final ForgeConfigSpec.BooleanValue NAME_MOBS;
    public static final ForgeConfigSpec.DoubleValue FLANK_CHANCE;
    public static final ForgeConfigSpec.DoubleValue FLANK_SPEED;
    public static final ForgeConfigSpec.DoubleValue FLANK_AMOUNT;
    public static final ForgeConfigSpec.DoubleValue FLANK_REPOSITION_TRIGGER;
    public static final ForgeConfigSpec.BooleanValue FLANK_MOBS_LEAVE_ARENA;
    public static final ForgeConfigSpec.BooleanValue MOBS_DROP_LOOT;
    public static final ForgeConfigSpec.BooleanValue MOBS_CAN_LEAVE_ARENA;
    public static final ForgeConfigSpec.BooleanValue GLITCH_CAN_LEAVE_ARENA;
    // [departure]
    private static final ForgeConfigSpec.IntValue[] CONSECUTIVE_LIMITS = new ForgeConfigSpec.IntValue[5];
    private static final ForgeConfigSpec.IntValue[] TOTAL_LIMITS = new ForgeConfigSpec.IntValue[5];
    public static final ForgeConfigSpec.BooleanValue DEPARTURE_APPLIES_TO_JOINERS;
    public static final ForgeConfigSpec.BooleanValue ALL_PLAYERS_REQUIRED;
    public static final ForgeConfigSpec.IntValue DEPARTURE_TIME_WARNING;
    public static final ForgeConfigSpec.IntValue DEPARTURE_SAFETY_RANGE;
    public static final ForgeConfigSpec.DoubleValue DEPARTURE_DAMAGE_PER_SECOND;
    private static final ForgeConfigSpec.IntValue[] DEPARTURE_LIMITS = new ForgeConfigSpec.IntValue[5];
    // [passiveMobs]
    public static final ForgeConfigSpec.BooleanValue PASSIVE_MOBS_ATTACK;
    public static final ForgeConfigSpec.BooleanValue PROJECTILE_MOBS_USE_PROJECTILES;
    public static final ForgeConfigSpec.DoubleValue PASSIVE_MOB_ATTACK_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue PASSIVE_ATTACK_FREQUENCY;
    public static final ForgeConfigSpec.DoubleValue PASSIVE_REACTION_LATENCY;
    public static final ForgeConfigSpec.DoubleValue PASSIVE_SPEED;
    // [slimes]
    public static final ForgeConfigSpec.IntValue SLIME_CHILDREN_ON_DEATH;
    // [systemGlitch]
    public static final ForgeConfigSpec.DoubleValue SYSTEM_GLITCH_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SYSTEM_GLITCH_HEALTH_MULTIPLIER;
    public static final ForgeConfigSpec.DoubleValue SYSTEM_GLITCH_DAMAGE_LIMIT;
    public static final ForgeConfigSpec.DoubleValue SYSTEM_GLITCH_SPECIAL_CHANCE;
    public static final ForgeConfigSpec.BooleanValue SYSTEM_GLITCH_ATTACK_EFFECTS;
    public static final ForgeConfigSpec.DoubleValue SYSTEM_GLITCH_TELEPORT_CHANCE;
    public static final ForgeConfigSpec.IntValue SYSTEM_GLITCH_TELEPORT_MIN_DISTANCE;
    public static final ForgeConfigSpec.IntValue SYSTEM_GLITCH_TELEPORT_DELAY;
    public static final ForgeConfigSpec.IntValue SYSTEM_GLITCH_TELEPORT_RADIUS;
    // client
    public static final ForgeConfigSpec.IntValue OUTLINE_RENDER_DISTANCE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Rules of the training fights.").push("general");
        RESET_KILLS_ON_ABANDON = b
            .comment("If true, abandoning a fight (leaving the arena too long, or pressing Abort) resets the model's kill",
                "progress for its current tier, so all the kills must be earned again before it can be upgraded.")
            .define("resetKillsOnAbandon", false);
        BLOCK_SIM_CHAMBER_UPGRADES = b
            .comment("If true, Hostile Neural Networks' 'Sim Chamber Upgrades Model' setting is forced to 0 so the",
                "Simulation Chamber cannot push a model over a tier boundary. Tier upgrades then only happen at the pedestal.")
            .define("blockSimChamberUpgrades", true);
            ARENA_REQUIRED_TO_ATTACK = b
            .comment("If true, players cannot hit simulated mobs (using either melee or projectiles) while they are outside the arena.",
                "Creative players are exempt.")
            .define("arenaRequiredForPlayersToAttack", true);
        PLAYER_KILLS_ONLY = b
            .comment("If true, simulated mobs cannot be killed by anything except a player (or a player's projectile, fire",
                "aspect, etc.). Other damage - other mobs, explosions, falling, lava - can still hurt them but will",
                "never take them below 1 health. /kill and the void still work.")
            .define("playerKillsOnly", true);
        MIN_CHALLENGE_TIER = b
            .comment("Lowest tier a model must be at for the 'Challenge undefeated mobs' button to appear when it does not",
                "have enough kills yet. Tier numbers: 1 = Faulty, 2 = Basic, 3 = Advanced, 4 = Superior.",
                "Models below this tier show 'More mobs required from the world'. 5+ means no model can take the challenge.",
                "(Fights can also be forbidden per mob with \"allowChallenge\": false in its wave file.)")
            .defineInRange("minimumTierForChallenge", 2, 1, 1000);
        FAIL_ON_ANY_DEATH = b
            .comment("If true, the fight ends (no reward) as soon as any player is killed by a mob of the arena. If false, it continues",
                "as long as the departure rules are met (a dead player counts as away).")
            .define("failOnAnyDeath", true);
        NON_PLAYER_DAMAGE_MODIFIER = b
            .comment("Multiplier for the damage simulated mobs take that is NOT caused by a player (other mobs, explosions, fire, falling...).",
                "1 = unchanged, 0.5 = half, 0 = none. Damage from players is never changed.")
            .defineInRange("nonPlayerDamageModifier", 0.5, 0.0, 10.0);
        b.pop();

        b.comment("How simulated mobs look and move. Their name tag text is in the lang file (entity.hnntraining.simulated_named).").push("simulatedMobs");
        MOB_OUTLINE = b
            .comment("If true, simulated mobs glow with a coloured outline (visible through walls).")
            .define("mobOutline", true);
        MOB_OUTLINE_COLOR = b
            .comment("Outline colour, by Minecraft's colour name: black, dark_blue, dark_green, dark_aqua, dark_red, dark_purple,",
                "gold, gray, dark_gray, blue, green, aqua, red, light_purple, yellow, white.")
            .define("mobOutlineColor", "aqua", o -> o instanceof String str && namedColor(str) != null);
        NAME_MOBS = b
            .comment("If true, simulated mobs show a name tag above their head.")
            .define("nameMobs", true);
        FLANK_CHANCE = b
            .comment("Chance (0.0 - 1.0) that a simulated mob flanks around the arena to reach the player instead of walking",
                "straight at them (0.1 = 10%). Applies to any kind of mob except jockeys and their mounts. 0 turns flanking off.")
            .defineInRange("flankChance", 0.1, 0.0, 1.0);
        FLANK_SPEED = b
            .comment("Speed multiplier (0.1 - 1) of a flanking mob while it runs round the arena, before it charges.")
            .defineInRange("flankSpeedMultiplier", 0.8, 0.1, 1.0);
        FLANK_AMOUNT = b
            .comment("How much longer a flanking mob's route to the player is than normal routing: 0.3 = 30% longer.")
            .defineInRange("flankAmount", 0.3, 0.0, 5.0);
        FLANK_REPOSITION_TRIGGER = b
            .comment("After a flanking mob has hit the player, it flanks again once a player moves this many blocks away from it.")
            .defineInRange("flankRepositionTrigger", 5.0, 1.0, 64.0);
        FLANK_MOBS_LEAVE_ARENA = b
            .comment("If true, flanking mobs may leave the arena while they flank (and for a few seconds after), to attack from behind,",
                "even when mobsCanLeaveArena is false.")
            .define("flankMobsLeaveArena", true);
        MOBS_DROP_LOOT = b
            .comment("If true, simulated mobs also drop their normal loot and experience (besides the drops listed in the wave files).",
                "Their gear never drops.")
            .define("mobsDropLoot", false);
        MOBS_CAN_LEAVE_ARENA = b
            .comment("If true, simulated mobs may walk (or be knocked or teleport) out of the arena. By default they are held inside.")
            .define("mobsCanLeaveArena", true);
        GLITCH_CAN_LEAVE_ARENA = b
            .comment("Same as mobsCanLeaveArena, but for the System Glitch.")
            .define("glitchCanLeaveArena", true);
        b.pop();

        b.comment("What happens when players leave the arena during a fight. The time limits (fight aborted when the arena stays empty)",
            "and the distance rules (arenaDepartureLimit, safety range, damage) are independent and can be used together.").push("departure");
        DEPARTURE_TIME_WARNING = b
            .comment("When the time left before an abort is this many seconds or less, a countdown is shown on the action bar.",
                "0 = never show it. Equal to a time limit (or more) = show it the whole time players are away.")
            .defineInRange("departureTimeWarning", 20, 0, 7200);
        DEPARTURE_APPLIES_TO_JOINERS = b
            .comment("If true, every departure rule (time limits, distance limits, damage) also applies to players who enter the arena",
                "after the fight began. If false, only the players who were inside when it began count; others are ignored.")
            .define("arenaDepartureAppliesToJoiners", true);
        ALL_PLAYERS_REQUIRED = b
            .comment("Applies to the time limits only (distance rules always apply to each player). If false, the fight carries on as long",
                "as one player is inside the arena; the time limits only run while it is empty. If true, every player must stay in the",
                "arena: each player has their own time limits, and one player staying away too long aborts the fight for everyone.")
            .define("allPlayersInArenaFightingRequired", false);
        DEPARTURE_SAFETY_RANGE = b
            .comment("Only with an arenaDepartureLimit: how many blocks beyond the arena edge a player may go before damage starts.",
                "It cannot be larger than the limit of that fight's tier: that is the furthest anybody may go.",
                "-1 = damage never applies (players are only held back at the limit).")
            .defineInRange("arenaDepartureSafetyRange", -1, -1, 1000);
        DEPARTURE_DAMAGE_PER_SECOND = b
            .comment("Only with an arenaDepartureLimit: hearts of damage per second spent beyond the safety range, multiplied by",
                "the seconds spent there (0.5 hearts after the 1st second, 1 heart after the 2nd, ...). A hit that would be",
                "lethal kills at once (\"Doomed by <mob>\"; the wording is in the lang file).")
            .defineInRange("arenaDepartureDamage", 0.0, 0.0, 10.0);
        String[] tierNames = {"faulty", "basic", "advanced", "superior", "selfAware"};
        b.comment("Seconds the arena may be empty, in a row, before the fight is aborted, per model tier (the model's tier at the",
            "start of the fight). -1 turns the limit off for that tier.").push("consecutiveDepartureTimeLimit");
        for (int i = 0; i < tierNames.length; i++) CONSECUTIVE_LIMITS[i] = b.defineInRange(tierNames[i], 30, -1, 3600);
        b.pop();
        b.comment("Total seconds the arena may be empty, added up over the whole fight, before it is aborted, per model tier.",
            "-1 turns the limit off for that tier.").push("totalDepartureTimeLimit");
        for (int i = 0; i < tierNames.length; i++) TOTAL_LIMITS[i] = b.defineInRange(tierNames[i], -1, -1, 7200);
        b.pop();
        b.comment("The furthest a player may be from the arena edge during a fight of each model tier (the model's tier at the start).",
            "-1 = no distance rules for that tier.",
            "0  = players cannot leave the arena at all (they are moved back inside).",
            "1+ = players are moved back inside beyond this distance. Between arenaDepartureSafetyRange and this distance they take",
            "     damage that grows every second.").push("arenaDepartureLimit");
        for (int i = 0; i < tierNames.length; i++) {
            DEPARTURE_LIMITS[i] = b.defineInRange(tierNames[i], i == 3 ? 0 : -1, -1, 1000);
        }
        b.pop().pop();

        b.comment("Animals, fish, squid, bats and other passive mobs fight back in simulations.").push("passiveMobs");
        PROJECTILE_MOBS_USE_PROJECTILES = b
            .comment("If true, passive simulated mobs that throw things (like snow golems) always attack the player with their",
                "projectiles instead of biting. Their snowballs deal passiveMobAttackDamage.")
            .define("projectileMobsUseProjectiles", true);
        PASSIVE_MOBS_ATTACK = b
            .comment("If true, passive simulated mobs chase and bite the player instead of fleeing.")
            .define("passiveMobsAttack", true);
        PASSIVE_MOB_ATTACK_DAMAGE = b
            .comment("Damage per bite of a passive simulated mob.")
            .defineInRange("passiveMobAttackDamage", 2.0, 0.5, 100.0);
        PASSIVE_ATTACK_FREQUENCY = b
            .comment("How often passive mobs bite, as a multiplier of the base rate of one bite per second:",
                "0.5 = a bite every two seconds; 2.0 = twice per second.")
            .defineInRange("passiveAttackFrequency", 0.7, 0.1, 10.0);
        PASSIVE_REACTION_LATENCY = b
            .comment("Chance (0.0 - 1.0) that a passive mob waits a random 1 to 3 seconds before it starts moving towards the",
                "player, so the player is not swarmed at once (0.5 = half of them). 0 = they all react immediately.")
            .defineInRange("passiveReactionLatency", 0.5, 0.0, 1.0);
        PASSIVE_SPEED = b
            .comment("Movement speed of passive simulated mobs as a multiplier of their normal speed (0.7 = 30% slower).")
            .defineInRange("passiveSpeedMultiplier", 1.25, 0.1, 5.0);
        b.pop();

        b.comment("Slimes and magma cubes split when they die.").push("slimes");
        SLIME_CHILDREN_ON_DEATH = b
            .comment("Slimes and magma cubes of size 2 and up spawn between 2 and this many smaller children of the same kind when",
                "they die. Setting this to 1 will instead spawn only 1 child. Children count towards the mobs left. 0 turns the splitting off.")
            .defineInRange("slimeChildrenOnDeath", 4, 0, 8);
        b.pop();

        b.comment("System Glitch Rules").push("systemGlitch");
        b.push("spawning");
        SYSTEM_GLITCH_CHANCE = b
            .comment("Chance (0.0 - 1.0) that a fight gets a System Glitch as an extra mob in its last wave (0.1 = 10%). 0 turns it off.")
            .defineInRange("systemGlitchChance", 0.1, 0.0, 1.0);
        SYSTEM_GLITCH_HEALTH_MULTIPLIER = b
            .comment("Multiplies the System Glitch's health (base 100, scaled x0.5 to x1.5 by the model's tier).")
            .defineInRange("systemGlitchHealthMultiplier", 1.0, 0.1, 100.0);
        SYSTEM_GLITCH_DAMAGE_LIMIT = b
            .comment("The most health a single hit can take from the System Glitch. 0 = no limit.")
            .defineInRange("systemGlitchDamageLimit", 20.0, 0.0, 1000.0);
        b.pop().push("attacks");
        SYSTEM_GLITCH_SPECIAL_CHANCE = b
            .comment("Chance (0.0 - 1.0) that one of the System Glitch's attack opportunities (about every 2 seconds) is a Guardian laser",
                "or a Warden sonic boom instead of a normal attack (0.1 = 10%). 0 turns them off.")
            .defineInRange("systemGlitchSpecialAttackChance", 0.1, 0.0, 1.0);
        SYSTEM_GLITCH_ATTACK_EFFECTS = b
            .comment("If true, every System Glitch attack that hits gives the player a random effect for 2 seconds (level I).")
            .define("systemGlitchAttackEffects", true);
        b.pop().push("teleport");
        SYSTEM_GLITCH_TELEPORT_CHANCE = b
            .comment("Chance per tick (0 - 1) that the System Glitch teleports next to its target once its delay is over. 0 = never teleports.")
            .defineInRange("systemGlitchTeleportChance", 0.05, 0.0, 1.0);
        SYSTEM_GLITCH_TELEPORT_MIN_DISTANCE = b
            .comment("It only teleports when its target is at least this many blocks away.")
            .defineInRange("systemGlitchTeleportMinDistance", 5, 0, 64);
        SYSTEM_GLITCH_TELEPORT_DELAY = b
            .comment("Ticks it must wait after a teleport before it can teleport again.")
            .defineInRange("systemGlitchTeleportDelay", 100, 0, 6000);
        SYSTEM_GLITCH_TELEPORT_RADIUS = b
            .comment("It lands up to this many blocks away from its target.")
            .defineInRange("systemGlitchTeleportRadius", 2, 1, 10);
        b.pop().pop();
        SPEC = b.build();

        // Client config (config/hnntraining-client.toml)
        ForgeConfigSpec.Builder c = new ForgeConfigSpec.Builder();
        OUTLINE_RENDER_DISTANCE = c
            .comment("How close (in blocks) you must be to a Training Pedestal for its arena outline to be drawn.",
                "Lower values save a small amount of rendering work.")
            .defineInRange("arenaOutlineRenderDistance", 48, 8, 64);
        CLIENT_SPEC = c.build();
    }

    /** Seconds from a time-limit option as ticks; -1 (off) becomes "never". */
    public static int ticksOrNever(int seconds) {
        return seconds < 0 ? Integer.MAX_VALUE : seconds * 20;
    }

    private static int tier(int index, int length) {
        return Math.max(0, Math.min(length - 1, index));
    }

    /** Seconds nobody may be in the arena in a row for a fight of this model tier (0 = Faulty .. 4 = Self-Aware); -1 = off. */
    public static int consecutiveLimit(int tierIndex) {
        return CONSECUTIVE_LIMITS[tier(tierIndex, CONSECUTIVE_LIMITS.length)].get();
    }

    /** Total seconds nobody may be in the arena for a fight of this model tier; -1 = off. */
    public static int totalLimit(int tierIndex) {
        return TOTAL_LIMITS[tier(tierIndex, TOTAL_LIMITS.length)].get();
    }

    /** The arena departure limit for a model tier (0 = Faulty .. 4 = Self-Aware); -1 means the time limits apply. */
    public static int departureLimit(int tierIndex) {
        return DEPARTURE_LIMITS[tier(tierIndex, DEPARTURE_LIMITS.length)].get();
    }

    /** A Minecraft colour by its name ("aqua", "dark_blue", ...), or null. */
    public static net.minecraft.ChatFormatting namedColor(String name) {
        String n = name.trim();
        for (net.minecraft.ChatFormatting f : net.minecraft.ChatFormatting.values()) {
            if (f.isColor() && f.getName().equalsIgnoreCase(n)) return f;
        }
        return null;
    }

    private TrainingConfig() {}
}
