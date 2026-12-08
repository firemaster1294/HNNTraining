package com.icemaster1294.hnntraining.wave;

import com.icemaster1294.hnntraining.wave.TrainingSet.EnemyEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.WaveEntry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.List;

/** Builds the pre-fight summary: only how many mobs each wave brings (a range when some spawns are chance based). */
public final class WaveSummary {
    private WaveSummary() {}

    public static CompoundTag build(List<WaveEntry> waves) {
        CompoundTag tag = new CompoundTag();
        ListTag perWave = new ListTag();
        int totalMin = 0, totalMax = 0;

        for (WaveEntry w : waves) {
            int min = 0, max = 0;
            for (EnemyEntry e : w.enemies()) {
                max += e.amount();
                if (e.chance() >= 1.0) min += e.amount();
            }
            CompoundTag wt = new CompoundTag();
            wt.putInt("Min", min);
            wt.putInt("Max", max);
            perWave.add(wt);
            totalMin += min;
            totalMax += max;
        }
        tag.putInt("Waves", waves.size());
        tag.putInt("Min", totalMin);
        tag.putInt("Max", totalMax);
        tag.put("PerWave", perWave);
        return tag;
    }
}
