package com.fitlogtimer.dto.stats;

import java.util.Map;

public record CombinedMultiYearDTO(
        int nbReps,
        MaxWeightWith1RMAndDateDTO personalBest,
        Map<Integer, YearlyBestWithColorDTO> bestsByYear
) {
    public MaxWeightWith1RMAndDateDTO getYearlyBest(int year) {
        YearlyBestWithColorDTO yearlyBestWithTrend = bestsByYear.get(year);
        return (yearlyBestWithTrend != null) ? yearlyBestWithTrend.maxWeightPlus() : null;
    }

}
