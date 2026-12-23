package com.fitlogtimer.dto.stats;

public record YearlyBestWithColorDTO(
        MaxWeightWith1RMAndDateDTO maxWeightPlus,
        Double absoluteRatio,
        String absoluteColor
) {
}
