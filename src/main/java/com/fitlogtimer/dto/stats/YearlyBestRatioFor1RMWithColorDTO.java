package com.fitlogtimer.dto.stats;

import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateFor1RMDTO;

public record YearlyBestRatioFor1RMWithColorDTO(
        ExerciseSetWithBodyWeightAndDateFor1RMDTO bestRatio,
        Double absoluteRatio,
        String absoluteColor
) {
}
