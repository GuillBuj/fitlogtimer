package com.fitlogtimer.dto.stats;

import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateDTO;

public record YearlyBestRatioWithColorDTO(
        ExerciseSetWithBodyWeightAndDateDTO bestRatio,
        Double absoluteRatio,
        String absoluteColor
) {
}
