package com.fitlogtimer.service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.Year;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.fitlogtimer.constants.ExerciseSetType;
import com.fitlogtimer.dto.ExerciseSetFor1RMCalcDTO;
import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateDTO;
import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateFor1RMDTO;
import com.fitlogtimer.dto.preference.ExercisePreferenceDTO;
import com.fitlogtimer.dto.stats.YearlyBestRatioFor1RMWithColorDTO;
import com.fitlogtimer.dto.stats.YearlyBestRatioWithColorDTO;
import com.fitlogtimer.dto.stats.*;
import com.fitlogtimer.enums.PeriodType;
import com.fitlogtimer.enums.Trend;
import com.fitlogtimer.model.Exercise;
import com.fitlogtimer.model.sets.BodyweightSet;
import com.fitlogtimer.model.sets.IsometricSet;
import com.fitlogtimer.repository.ExerciseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.fitlogtimer.model.ExerciseSet;
import com.fitlogtimer.model.sets.FreeWeightSet;
import com.fitlogtimer.repository.ExerciseSetRepository;

import lombok.AllArgsConstructor;

@Service
@AllArgsConstructor
@Slf4j
public class StatsService {

    private static final int[] BIG4_PCT_WEIGHTS = {5, 4, 3, 2};
    private static final double PCT_SUB = 0.70;
    private static final double PCT_BONUS_1 = 0.003;
    private static final double PCT_BONUS_2 = 0.005;
    private static final double PCT_BONUS_3 = 0.006;

    private final ExerciseSetRepository exerciseSetRepository;
    private final ExerciseRepository exerciseRepository;
    private final ExercisePreferenceService exercisePreferenceService;

    @FunctionalInterface
    private interface MaxWeightFetcher {
        MaxWeightWithDateDTO fetch(int repNumber);
    }

    public MaxWeightWithDateDTO maxByExAndReps(int exerciseId, int nbReps) {
        List<ExerciseSet> exerciseSets = exerciseSetRepository.findByExerciseIdOrderByWorkoutDateAndIdDesc(exerciseId);
    
        return exerciseSets.stream()
            .filter(set -> set instanceof FreeWeightSet) // on ne considère que les FreeWeight
            .map(set -> (FreeWeightSet) set)
            .filter(set -> set.getRepNumber() >= nbReps)
            .max(Comparator.comparingDouble(FreeWeightSet::getWeight))
            .map(set -> new MaxWeightWithDateDTO(set.getWeight(), set.getWorkout().getDate(), set.getWorkout().getId()))
            .orElse(new MaxWeightWithDateDTO(0.0, null, null));
    }

    public MaxWeightWithDateDTO maxWeightByExAndRepsForYear(int exerciseId, int repNumber, int year) {
        List<MaxWeightWithDateDTO> results = exerciseSetRepository
                .findMaxWeightByExerciseIdAndRepsAndYear(exerciseId, repNumber, year);

        return results.isEmpty()
                ? new MaxWeightWithDateDTO(0.0, null, null)
                : results.getFirst(); // la plus lourde
    }

    public List<CombinedMaxDTO> mergeMaxsByReps(
            Map<Integer, MaxWeightWith1RMAndDateDTO> personalBests,
            Map<Integer, MaxWeightWith1RMAndDateDTO> seasonBests
    ) {
        Set<Integer> allReps = new TreeSet<>();
        allReps.addAll(personalBests.keySet());
        allReps.addAll(seasonBests.keySet());

        List<CombinedMaxDTO> combined = new ArrayList<>();
        for (Integer reps : allReps) {
            MaxWeightWith1RMAndDateDTO personalBest = personalBests.get(reps);
            MaxWeightWith1RMAndDateDTO seasonBest = seasonBests.get(reps);
            combined.add(new CombinedMaxDTO(reps, personalBest, seasonBest));
        }

        return combined;
    }

    public CombinedSimpleMultiYearDTO mergeSimpleMultiYearMaxs(
            Map<Integer, MaxWithDateDTO> yearlyMaxRecords) {

        // Trouver le record absolu (personal best)
        MaxWithDateDTO personalBest = yearlyMaxRecords.values().stream()
                .max(Comparator.comparingInt(MaxWithDateDTO::maxValue))
                .orElse(null);

        // Créer la map avec les tendances
        Map<Integer, YearlyBestSimpleWithTrendDTO> bestsByYearWithTrend = new TreeMap<>();

        for (Map.Entry<Integer, MaxWithDateDTO> entry : yearlyMaxRecords.entrySet()) {
            int year = entry.getKey();
            MaxWithDateDTO currentYearRecord = entry.getValue();

            Trend trend = calculateSimpleTrend(year, yearlyMaxRecords);
            YearlyBestSimpleWithTrendDTO yearlyBestWithTrend =
                    new YearlyBestSimpleWithTrendDTO(currentYearRecord, trend);

            bestsByYearWithTrend.put(year, yearlyBestWithTrend);
        }

        return new CombinedSimpleMultiYearDTO(personalBest, bestsByYearWithTrend);
    }

    public Trend calculateSimpleTrend(Integer year, Map<Integer, MaxWithDateDTO> yearlyMaxRecords) {
        if (year == null || yearlyMaxRecords == null) {
            return Trend.NEUTRAL;
        }

        MaxWithDateDTO current = yearlyMaxRecords.get(year);
        if (current == null) return Trend.NEUTRAL;

        MaxWithDateDTO previous = yearlyMaxRecords.get(year - 1);
        if (previous != null) {
            return calculateTrend(current.maxValue(), previous.maxValue());
        }

        return Trend.NEUTRAL;
    }

    private Trend calculateTrend(int currentValue, int previousValue) {
        if (previousValue == 0) {
            return Trend.NEUTRAL;
        }

        double percentageChange = ((currentValue - previousValue) / (double) previousValue) * 100;

        if (percentageChange >= 5.0) {
            return Trend.UP;
        } else if (percentageChange > 0) {
            return Trend.SLIGHTLY_UP;
        } else if (percentageChange == 0) {
            return Trend.NEUTRAL;
        } else if (percentageChange > -5.0) {
            return Trend.SLIGHTLY_DOWN;
        } else {
            return Trend.DOWN;
        }
    }

    public Optional<MaxWithDateDTO> getMaxValueForExercise(int exerciseId, String exerciseType){
        return switch (exerciseType) {
            case ExerciseSetType.BODYWEIGHT -> exerciseSetRepository.findMaxRepsWithDateByExerciseId(exerciseId);
            case ExerciseSetType.ISOMETRIC -> exerciseSetRepository.findMaxDurationWithDateByExerciseId(exerciseId);
            default -> Optional.empty();
        };
    }

    public Map<Integer, MaxWithDateDTO> getYearlyMaxRecords(int exerciseId, String exerciseType) {
        log.info("exerciseId: {}, exerciseType: {}", exerciseId, exerciseType);

        Map<Integer, MaxWithDateDTO> yearlyMaxRecords = new HashMap<>();

        Integer firstYear = exerciseSetRepository.findFirstYearWithData(exerciseId);

        if (firstYear == null) {
            return yearlyMaxRecords;
        }

        int currentYear = Year.now().getValue();

        for (int year = firstYear; year <= currentYear; year++) {

            Optional<MaxWithDateDTO> maxRecord = getMaxRecordForYear(exerciseId, exerciseType, year);

            if (maxRecord.isPresent()) {
                yearlyMaxRecords.put(year, maxRecord.get());
            }
        }

        return yearlyMaxRecords;
    }

    private Optional<MaxWithDateDTO> getMaxRecordForYear(int exerciseId, String exerciseType, int year) {

        Optional<MaxWithDateDTO> result = Optional.empty();

        try {
            if (ExerciseSetType.BODYWEIGHT.equals(exerciseType)) {
                result = exerciseSetRepository.findMaxRepsWithDateByExerciseIdAndYear(exerciseId, year);
                log.info("BODYWEIGHT query result: {}", result);
            } else if (ExerciseSetType.ISOMETRIC.equals(exerciseType)) {
                result = exerciseSetRepository.findMaxDurationWithDateByExerciseIdAndYear(exerciseId, year);
                log.info("ISOMETRIC query result: {}", result);
            } else {
                log.warn("Unknown exercise type: {}", exerciseType);
            }
        } catch (Exception e) {
            log.error("Error in getMaxRecordForYear", e);
        }

        return result;
    }

    public List<CombinedMultiYearDTO> mergeMultiYearMaxsByReps(
            MaxsByRepsDTO personalBests,
            Map<Integer, MaxsByRepsDTO> bestsByYear,
            double pb) {

        Set<Integer> allReps = new TreeSet<>();

        allReps.addAll(personalBests.maxsByReps().keySet());

        for (MaxsByRepsDTO yearlyDTO : bestsByYear.values()) {
            allReps.addAll(yearlyDTO.maxsByReps().keySet());
        }

        MaxWeightWith1RMAndDateDTO historicalRecord =
                personalBests.maxsByReps().get(1);

        List<CombinedMultiYearDTO> combined = new ArrayList<>();

        for (Integer reps : allReps) {
            Map<Integer, YearlyBestWithColorDTO> bestsForRepByYear =
                    new TreeMap<>();

            for (Map.Entry<Integer, MaxsByRepsDTO> entry : bestsByYear.entrySet()) {
                int year = entry.getKey();

                MaxWeightWith1RMAndDateDTO performance =
                        entry.getValue().maxsByReps().get(reps);

                if (performance != null) {
                    Double trendRatio = calculateYearlyTrendRatio(year, reps, bestsByYear);
                    YearlyBestWithColorDTO yearlyBest = createYearlyBestWithColor(performance,trendRatio, pb);
                    bestsForRepByYear.put(year, yearlyBest);
                }
            }

            MaxWeightWith1RMAndDateDTO personalBest =
                    personalBests.maxsByReps().get(reps);

            YearlyBestWithColorDTO personalBestWithColor = createYearlyBestWithColor(personalBest,null, pb);

            bestsForRepByYear.put(0, personalBestWithColor);

            combined.add(new CombinedMultiYearDTO(reps, personalBest, bestsForRepByYear));
        }

        return combined;
    }

    private YearlyBestWithColorDTO createYearlyBestWithColor(
            MaxWeightWith1RMAndDateDTO performance,
            Double trendRatio,
            double historicalPB) {

        if (performance == null) {
            return new YearlyBestWithColorDTO(null, null, null);
        }

        Double absoluteRatio = calculateAbsoluteRatio(
                performance.RMest(),
                historicalPB
        );

        String trendColor = trendRatio == null
                ? null
                : generateStyle(computeTrendColor(trendRatio), true);

        String absoluteColor = generateStyle(
                computeAbsoluteColor(absoluteRatio),
                true
        );

        return new YearlyBestWithColorDTO(
                performance,
                absoluteRatio,
                absoluteColor
        );
    }

    private double calculateAbsoluteRatio(double value, double reference) {
        if (reference <= 0) return 0.0;

        return Math.min(value / reference, 1.0);
    }

    private Double calculateYearlyTrendRatio(int year, int reps, Map<Integer, MaxsByRepsDTO> bestsByYear) {

        MaxWeightWith1RMAndDateDTO current = bestsByYear.get(year).maxsByReps().get(reps);

        if (current == null) return null;

        MaxWeightWith1RMAndDateDTO previous = null;

        for (int previousYear : bestsByYear.keySet().stream()
                .filter(y -> y < year)
                .sorted(Comparator.reverseOrder())
                .toList()) {
            previous = bestsByYear.get(previousYear).maxsByReps().get(reps);
            if (previous != null) break;
        }

        if (previous == null || previous.RMest() <= 0) return null;

        return current.RMest() / previous.RMest();
    }

    public MaxsByRepsDTO mapFilteredMaxWeightsByReps(int exerciseId) {
        return mapFilteredMaxWeightsByReps(exerciseId, this::maxByExAndReps);
    }

    public MaxsByRepsDTO mapFilteredMaxWeightsByRepsForYear(int exerciseId, int year) {
        return mapFilteredMaxWeightsByReps(exerciseId, (exId, reps) -> maxWeightByExAndRepsForYear(exId, reps, year));
    }

    public Map<Integer, MaxsByRepsDTO> mapFilteredMaxWeightsByRepsForAllYears(int exerciseId) {
        Integer firstYear = exerciseSetRepository.findFirstYearWithData(exerciseId);
        int currentYear = LocalDate.now().getYear();

        if (firstYear == null) {
            return Collections.emptyMap();
        }

        Map<Integer, MaxsByRepsDTO> result = new TreeMap<>();
        for (int year = firstYear; year <= currentYear; year++) {
            MaxsByRepsDTO dto = mapFilteredMaxWeightsByRepsForYear(exerciseId, year);
            result.put(year, dto);
        }

        return result;
    }

    private MaxsByRepsDTO mapFilteredMaxWeightsByReps(int exerciseId,
                                                      BiFunction<Integer, Integer, MaxWeightWithDateDTO> fetcher) {
        Map<Integer, MaxWeightWith1RMAndDateDTO> filtered = filterBestPerformances(exerciseId, fetcher);
        return new MaxsByRepsDTO(filtered);
    }

    private Map<Integer, MaxWeightWith1RMAndDateDTO> filterBestPerformances(
            int exerciseId,
            BiFunction<Integer, Integer, MaxWeightWithDateDTO> fetcher) {
        Map<Integer, MaxWeightWith1RMAndDateDTO> bestByReps = new TreeMap<>();

        double currentMaxWeight = 0;

        // Parcours décroissant : des plus grosses reps aux plus petites
        for (int nbReps = 30; nbReps >= 1; nbReps--) {
            MaxWeightWithDateDTO dto = fetcher.apply(exerciseId, nbReps);
            double weight = dto.maxWeight();
            if (weight == 0) continue;

            // Si cette perf n'est pas éclipsée par une à + de reps
            if (weight > currentMaxWeight) {
                currentMaxWeight = weight;

                bestByReps.put(nbReps, new MaxWeightWith1RMAndDateDTO(
                        weight,
                        calculateOneRepMax(nbReps, weight),
                        dto.date(),
                        dto.workoutId()
                ));
            }
        }

        return bestByReps;
    }

    private MaxsByRepsDTO mapMaxWeightsByRepsGeneric(List<Integer> repNumbers, MaxWeightFetcher fetcher) {
        Map<Integer, MaxWeightWith1RMAndDateDTO> result = new HashMap<>();

        for (int nbReps : repNumbers) {
            MaxWeightWithDateDTO maxDTO = fetcher.fetch(nbReps);
            if (maxDTO == null || maxDTO.date() == null) continue;

            double weight = maxDTO.maxWeight();
            MaxWeightWith1RMAndDateDTO with1RM = new MaxWeightWith1RMAndDateDTO(
                    weight,
                    calculateOneRepMax(nbReps, weight),
                    maxDTO.date(),
                    maxDTO.workoutId()
            );
            result.put(nbReps, with1RM);
        }

        return new MaxsByRepsDTO(result);
    }

    public MaxsByRepsDTO mapMaxWeightsByReps(int exerciseId, List<Integer> repNumbers) {
        return mapMaxWeightsByRepsGeneric(repNumbers,
                rep -> maxByExAndReps(exerciseId, rep));
    }

    public MaxsByRepsDTO mapMaxWeightsByRepsForYear(int exerciseId, List<Integer> repNumbers, int year) {
        return mapMaxWeightsByRepsGeneric(repNumbers,
                rep -> maxWeightByExAndRepsForYear(exerciseId, rep, year));
    }

    public double getPersonalBest(int exerciseId){
        Double personalBest = exerciseSetRepository.findMaxWeightByExerciseId(exerciseId);
        return personalBest != null ? personalBest : 0.0;
    }

    public double getPersonalBest(int exerciseId, int minRep){
        Double personalBest = exerciseSetRepository.findMaxWeightByExerciseId(exerciseId, minRep);
        return personalBest != null ? personalBest : 0.0;
    }

    public double getSeasonBestWeight(int exerciseId, int minRep){
        Double personalBest = exerciseSetRepository.findMaxWeightByExerciseIdAndYear(exerciseId, minRep, LocalDate.now().getYear());
        return personalBest != null ? personalBest : 0.0;
    }

    public double getPersonalBestReps(int exerciseId){
        Integer maxReps = exerciseSetRepository.findMaxRepsByExerciseId(exerciseId);
        return (maxReps != null) ? maxReps.doubleValue() : 0.0;
    }

    public double getSeasonBestReps(int exerciseId){
        Integer maxReps = exerciseSetRepository.findMaxRepsByExerciseIdAndYear(exerciseId, LocalDate.now().getYear());
        return maxReps != null ? maxReps.doubleValue() : 0.0;
    }

    public double getPersonalBestDuration(int exerciseId){
        Integer maxDuration = exerciseSetRepository.findMaxDurationByExerciseId(exerciseId);
        return (maxDuration != null) ? maxDuration.doubleValue() : 0.0;
    }

    public double getSeasonBestDuration(int exerciseId){
        Integer seasonBest = exerciseSetRepository.findMaxDurationByExerciseIdAndYear(exerciseId, LocalDate.now().getYear());
        return seasonBest != null ? seasonBest.doubleValue() : 0.0;
    }

    public double getPersonalBestZero(int exerciseId){
        return Optional.ofNullable(exerciseSetRepository.findMaxRepsByExerciseId(exerciseId))
                   .map(Integer::doubleValue)
                   .orElse(0.0);
    }

    public double getBest1RMest(int exerciseId){
        
        List<Integer> listRepNumbers = IntStream.rangeClosed(1, 15)
                                     .boxed()  // Convertir les int en Integer
                                     .collect(Collectors.toList());

        MaxsByRepsDTO mapMaxsByReps = mapMaxWeightsByReps(exerciseId, listRepNumbers);

        Map<Integer, MaxWeightWith1RMAndDateDTO> maxsByReps = mapMaxsByReps.maxsByReps();

        return maxsByReps.values().stream()
            .mapToDouble(MaxWeightWith1RMAndDateDTO::RMest)
            .max()
            .orElse(0.0);
    }

    public double getSeasonBest1RMest(int exerciseId){
        return getBest1RMestByYear(exerciseId, LocalDate.now().getYear());
    }

    public double getBest1RMestByYear(int exerciseId, int year) {
        List<Integer> listRepNumbers = IntStream.rangeClosed(1, 15)
                .boxed()
                .collect(Collectors.toList());

        MaxsByRepsDTO mapMaxsByReps = mapMaxWeightsByRepsForYear(exerciseId, listRepNumbers, year);

        Map<Integer, MaxWeightWith1RMAndDateDTO> maxsByReps = mapMaxsByReps.maxsByReps();

        return maxsByReps.values().stream()
                .mapToDouble(MaxWeightWith1RMAndDateDTO::RMest)
                .max()
                .orElse(0.0);
    }

    public List<RecordHistoryItemDTO> getMinimalRecordHistory(int exerciseId) {

        List<RecordHistoryItemDTO> list = getRecordHistory(exerciseId);
        if (list.isEmpty()) return Collections.emptyList();

        List<RecordHistoryItemDTO> minimalRecordHistory = new ArrayList<>();
        Set<Double> seenWeights = new HashSet<>();

        RecordHistoryItemDTO lastAdded = null;

        for (RecordHistoryItemDTO current : list) {
            // garde la date la plus ancienne si meme poids
            if (seenWeights.contains(current.weight())) {
                continue;
            }

            // garde le plus lourd si meme date
            if (lastAdded != null && current.date().equals(lastAdded.date())) {
                if (current.weight() > lastAdded.weight()) {
                    minimalRecordHistory.set(minimalRecordHistory.size() - 1, current);
                    lastAdded = current;
                }
                continue;
            }

            minimalRecordHistory.add(current);
            seenWeights.add(current.weight());
            lastAdded = current;
        }

        return minimalRecordHistory;
    }

    public List<RecordHistoryItemDTO> getRecordHistory(int exerciseId) {

        return getRecordHistory(exerciseId, 1);
    }

    // minRepsOrWeight selon le sous-type d'ExerciseSet
    public List<RecordHistoryItemDTO> getRecordHistory(int exerciseId, int minRepsOrWeight) {
        List<ExerciseSet> sets = exerciseSetRepository.findAllSetsByDateAndMinReps(exerciseId, minRepsOrWeight);
        List<RecordHistoryItemDTO> recordHistory = new ArrayList<>();

        double currentBestWeight = 0;
        double currentBestNbReps = 0;
        double bestWeightBodyweight = 0;
        int currentBestDurationS = 0;

        for (ExerciseSet set : sets) {
            if (set instanceof FreeWeightSet freeWeightSet && freeWeightSet.getWeight() != null) {
                double weight = freeWeightSet.getWeight();

                if (weight > currentBestWeight || (weight == currentBestWeight && set.getWorkout().getBodyWeight() < bestWeightBodyweight && set.getWorkout().getBodyWeight() != 0.0)) {
                    currentBestWeight = weight;
                    bestWeightBodyweight = set.getWorkout().getBodyWeight();

                    recordHistory.add(new RecordHistoryItemDTO(
                            weight,
                            set.getRepNumber(),
                            0,
                            set.getWorkout().getDate(),
                            bestWeightBodyweight,
                            weight/bestWeightBodyweight,
                            set.getWorkout().getId()
                    ));
                }
            } else if (set instanceof BodyweightSet bodyweightSet) {
                int nbReps = bodyweightSet.getRepNumber();

                if (nbReps > currentBestNbReps) {
                    currentBestNbReps = nbReps;

                    recordHistory.add(new RecordHistoryItemDTO(
                            0.0,
                            nbReps,
                            0,
                            set.getWorkout().getDate(),
                            set.getWorkout().getBodyWeight(),
                            0.0,
                            set.getWorkout().getId()
                    ));
                }
            } else if (set instanceof IsometricSet isometricSet) {
                int durationS = isometricSet.getDurationS();
                log.info("durationS: {}", durationS);

                // CORRECTION : Comparer avec le record actuel
                if (durationS > currentBestDurationS) {
                    currentBestDurationS = durationS;
                    log.info("currentBestDurationS: {}", currentBestDurationS);

                    recordHistory.add(new RecordHistoryItemDTO(
                            0.0,
                            0,
                            durationS,
                            set.getWorkout().getDate(),
                            set.getWorkout().getBodyWeight(),
                            0.0,
                            set.getWorkout().getId()
                    ));
                }
            }
        }

        Collections.reverse(recordHistory);
        log.info("recordHistory: {}", recordHistory);
        return recordHistory;
    }

    public ExerciseSetWithBodyWeightAndDateDTO getTopMaxRatioSet(int exerciseId) {
        return exerciseSetRepository.findTopMaxRatioSet(exerciseId).orElse(null);
    }

    public Map<Integer, YearlyBestRatioWithColorDTO> getTopMaxRatioSetByYears(int exerciseId) {
        List<ExerciseSetWithBodyWeightAndDateDTO> allSets =
                exerciseSetRepository.findYearlyMaxRatioSets(exerciseId);

        // Calcul du ratio pour chaque performance
        List<ExerciseSetWithBodyWeightAndDateDTO> setsWithRatio = allSets.stream()
                .filter(dto -> dto.bodyWeight() > 0)
                .map(dto -> new ExerciseSetWithBodyWeightAndDateDTO(
                        dto.id(),
                        dto.exercise(),
                        dto.repNumber(),
                        dto.weight(),
                        dto.bodyWeight(),
                        dto.idWorkout(),
                        dto.workoutDate(),
                        dto.weight() / dto.bodyWeight()
                ))
                .toList();

        // Meilleur ratio historique, toutes années confondues
        double reference = setsWithRatio.stream()
                .mapToDouble(ExerciseSetWithBodyWeightAndDateDTO::ratio)
                .max()
                .orElse(0.0);

        Map<Integer, ExerciseSetWithBodyWeightAndDateDTO> bestByYear = setsWithRatio.stream()
                .collect(Collectors.toMap(
                        dto -> dto.workoutDate().getYear(),
                        Function.identity(),
                        (existing, replacement) ->
                                replacement.ratio() > existing.ratio() ? replacement : existing
                ));

        List<Map.Entry<Integer, ExerciseSetWithBodyWeightAndDateDTO>> sortedEntries =
                new ArrayList<>(bestByYear.entrySet());
        sortedEntries.sort(Map.Entry.comparingByKey());

        Map<Integer, YearlyBestRatioWithColorDTO> result = new LinkedHashMap<>();

        for (Map.Entry<Integer, ExerciseSetWithBodyWeightAndDateDTO> entry : sortedEntries) {
            int year = entry.getKey();
            ExerciseSetWithBodyWeightAndDateDTO current = entry.getValue();

            double absoluteRatio = calculateAbsoluteRatio(current.ratio(), reference);
            String absoluteColor = generateStyle(computeAbsoluteColor(absoluteRatio),true);

            result.put(year, new YearlyBestRatioWithColorDTO(
                    current,
                    absoluteRatio,
                    absoluteColor
            ));
        }

        return result;
    }

    public List<RecordHistoryItemDTO> getMinimalRatioRecordHistory(int exerciseId) {

        List<RecordHistoryItemDTO> list = getRatioRecordHistory(exerciseId);
        if (list.isEmpty()) return Collections.emptyList();

        List<RecordHistoryItemDTO> minimalRecordHistory = new ArrayList<>();
        Set<Double> seenRatios = new HashSet<>();

        RecordHistoryItemDTO lastAdded = null;

        for (RecordHistoryItemDTO current : list) {

            // Garde la date la plus ancienne si même ratio
            if (seenRatios.contains(current.ratio())) {
                continue;
            }

            // Garde le meilleur ratio si même date
            if (lastAdded != null && current.date().equals(lastAdded.date())) {
                if (current.ratio() > lastAdded.ratio()) {
                    minimalRecordHistory.set(minimalRecordHistory.size() - 1, current);
                    lastAdded = current;
                    seenRatios.add(current.ratio());
                }
                continue;
            }

            minimalRecordHistory.add(current);
            seenRatios.add(current.ratio());
            lastAdded = current;
        }

        return minimalRecordHistory;
    }

    public List<RecordHistoryItemDTO> getRatioRecordHistory(int exerciseId) {
        return getRatioRecordHistory(exerciseId, 1);
    }

    public List<RecordHistoryItemDTO> getRatioRecordHistory(int exerciseId, int minRepsOrWeight) {

        List<ExerciseSetWithBodyWeightAndDateDTO> sets =
                exerciseSetRepository.findAllRatioSetsByDateAndMinReps(exerciseId, minRepsOrWeight);

        List<RecordHistoryItemDTO> recordHistory = new ArrayList<>();

        double currentBestRatio = 0;

        for (ExerciseSetWithBodyWeightAndDateDTO set : sets) {

            double ratio = set.ratio();

            if (ratio > currentBestRatio) {
                currentBestRatio = ratio;

                recordHistory.add(new RecordHistoryItemDTO(
                        set.weight(),
                        set.repNumber(),
                        0,
                        set.workoutDate(),
                        set.bodyWeight(),
                        currentBestRatio,
                        set.idWorkout()
                ));
            }
        }

        Collections.reverse(recordHistory);

        return recordHistory;
    }

    public ExerciseSetWithBodyWeightAndDateFor1RMDTO getTop1RMRatioSet(int exerciseId) {
        List<ExerciseSetWithBodyWeightAndDateFor1RMDTO> allSets =
                exerciseSetRepository.findAllSetsFor1RM(exerciseId);

        return allSets.stream()
                .map(dto -> new ExerciseSetWithBodyWeightAndDateFor1RMDTO(
                        dto.id(),
                        dto.exercise(),
                        dto.repNumber(),
                        dto.weight(),
                        dto.bodyWeight(),
                        dto.idWorkout(),
                        dto.workoutDate(),
                        calculateOneRepMax(dto.repNumber(), dto.weight()),
                        calculateOneRepMax(dto.repNumber(), dto.weight()) / dto.bodyWeight()
                ))
                .max(Comparator.comparingDouble(ExerciseSetWithBodyWeightAndDateFor1RMDTO::ratio))
                .orElse(null);
    }

    public Map<Integer, YearlyBestRatioFor1RMWithColorDTO> getTop1RMRatioSetByYears(int exerciseId) {

        List<ExerciseSetWithBodyWeightAndDateFor1RMDTO> allSets =
                exerciseSetRepository.findAllSetsFor1RM(exerciseId);

        // Calcul est1RM et ratio
        List<ExerciseSetWithBodyWeightAndDateFor1RMDTO> computedSets = allSets.stream()
                .filter(dto -> dto.bodyWeight() > 0)
                .map(dto -> {
                    double estimated1RM = calculateOneRepMax(dto.repNumber(), dto.weight());

                    return new ExerciseSetWithBodyWeightAndDateFor1RMDTO(
                            dto.id(),
                            dto.exercise(),
                            dto.repNumber(),
                            dto.weight(),
                            dto.bodyWeight(),
                            dto.idWorkout(),
                            dto.workoutDate(),
                            estimated1RM,
                            estimated1RM / dto.bodyWeight()
                    );
                })
                .toList();

        // Meilleur ratio historique, toutes années confondues
        double reference = computedSets.stream()
                .mapToDouble(ExerciseSetWithBodyWeightAndDateFor1RMDTO::ratio)
                .max()
                .orElse(0.0);

        // Regroupement par année avec le meilleur ratio
        Map<Integer, ExerciseSetWithBodyWeightAndDateFor1RMDTO> bestByYear = computedSets.stream()
                .collect(Collectors.toMap(
                        dto -> dto.workoutDate().getYear(),
                        Function.identity(),
                        (existing, replacement) ->
                                replacement.ratio() > existing.ratio() ? replacement : existing
                ));

        // Tri chronologique
        List<Map.Entry<Integer, ExerciseSetWithBodyWeightAndDateFor1RMDTO>> sortedEntries =
                new ArrayList<>(bestByYear.entrySet());
        sortedEntries.sort(Map.Entry.comparingByKey());

        Map<Integer, YearlyBestRatioFor1RMWithColorDTO> result = new LinkedHashMap<>();

        for (Map.Entry<Integer, ExerciseSetWithBodyWeightAndDateFor1RMDTO> entry : sortedEntries) {

            int year = entry.getKey();
            ExerciseSetWithBodyWeightAndDateFor1RMDTO current = entry.getValue();

            double absoluteRatio = calculateAbsoluteRatio(current.ratio(), reference);
            String absoluteColor = generateStyle(computeAbsoluteColor(absoluteRatio), true);

            result.put(year, new YearlyBestRatioFor1RMWithColorDTO(
                    current,
                    absoluteRatio,
                    absoluteColor
            ));
        }

        return result;
    }

    public double get1RMbase(int exerciseId){
        Exercise exercise = exerciseRepository.getReferenceById(exerciseId);
        int basePB = exercise.getBasePB();
        double personalBest = getPersonalBest(exerciseId, basePB);

        return calculateOneRepMax(basePB,personalBest);
    }

    //1RMest d'après un mix de 3 formules trouvées sur le net
    public static double calculateOneRepMax(int repNumber, double weight){
        
        double oneRepMax1 = weight * Math.pow(repNumber, 0.1);

        double oneRepMax;

        if(repNumber<10){
            oneRepMax = ((weight / (1.0278 - (0.0278 * repNumber))) + oneRepMax1) / 2;
        } else {
            oneRepMax = ((weight * (1 + (0.0333 * repNumber))) + oneRepMax1) / 2;
        }

        return Math.round(oneRepMax * 100) / 100.0;
    }

    public Trend calculateTrend(Integer year, Integer nbReps, Map<Integer, MaxsByRepsDTO> bestsByYear) {
        if (year == null || nbReps == null || bestsByYear == null) {
            return Trend.NEUTRAL;
        }

        // Récupère l'entrée des meilleures performances pour l'année en cours
        MaxsByRepsDTO currentYearData = bestsByYear.get(year);
        if (currentYearData == null) return Trend.NEUTRAL;

        // Récupère la performance pour la répétition donnée (nbReps)
        MaxWeightWith1RMAndDateDTO current = currentYearData.maxsByReps().get(nbReps);
        if (current == null) return Trend.NEUTRAL;

        // Compare avec l'année précédente (même nbReps si possible)
        MaxsByRepsDTO previousYearData = bestsByYear.get(year - 1);
        if (previousYearData != null) {
            MaxWeightWith1RMAndDateDTO previous = previousYearData.maxsByReps().get(nbReps);

            // Si on trouve une performance pour la même répétition
            if (previous != null) {
                return calculateTrend(current.maxWeight(), previous.maxWeight());
            } else {
                // Si on ne trouve pas la performance pour la répétition exacte, on compare avec des répétitions plus élevées
                return compareWithHigherReps(current, year, nbReps, bestsByYear);
            }
        }

        return Trend.NEUTRAL;
    }

    private Trend compareWithHigherReps(MaxWeightWith1RMAndDateDTO current, Integer year, Integer nbReps, Map<Integer, MaxsByRepsDTO> bestsByYear) {

        for (int higherReps = nbReps + 1; higherReps <= 30; higherReps++) {
            MaxsByRepsDTO previousYearData = bestsByYear.get(year - 1);
            if (previousYearData != null) {
                MaxWeightWith1RMAndDateDTO previousHigherReps = previousYearData.maxsByReps().get(higherReps);
                if (previousHigherReps != null) {
                    // Si on trouve une performance plus élevée pour l'année précédente, on compare avec celle-ci
                    return calculateTrend(current.maxWeight(), previousHigherReps.maxWeight());
                }
            }
        }

        return Trend.NEUTRAL;
    }

    private Trend calculateTrend(double current, double previous) {

        if (previous == 0) {
            return Trend.NEUTRAL;
        }

        double percentageChange = ((current - previous) / previous) * 100;

        if (percentageChange >= 5.0) {
            return Trend.UP;
        } else if (percentageChange > 0) {
            return Trend.SLIGHTLY_UP;
        } else if (percentageChange == 0) {
            return Trend.NEUTRAL;
        } else if (percentageChange > -5.0) {
            return Trend.SLIGHTLY_DOWN;
        } else {
            return Trend.DOWN;
        }
    }

    //TABLEAU RECAP DES GROS EXS - MAX
    public PeriodMaxTableResultDTO getPeriodMaxTableForAllVisible(
            PeriodType periodType
    ) throws IOException {

        List<Exercise> visibleExercises =
                exercisePreferenceService.getVisibleExercises("main");

        Set<Integer> big4Ids = exercisePreferenceService
                .getVisibleExercises("big4")
                .stream()
                .map(Exercise::getId)
                .collect(Collectors.toSet());

        Map<String, List<Double>> big4Ratios = new HashMap<>();
        Map<String, List<Double>> peripheralRatios = new HashMap<>();

        List<ExercisePeriodMaxTableDTO> table = visibleExercises.stream()
                .map(exercise -> {

                    Map<String, PeriodMaxWithTrendDTO> periodData =
                            getPeriodMaxWithTrend(exercise.getId(), periodType);

                    if (big4Ids.contains(exercise.getId())) {
                        periodData.forEach((period, data) -> {
                            if (data.absoluteRatio() != null) {
                                big4Ratios
                                        .computeIfAbsent(period, k -> new ArrayList<>())
                                        .add(data.absoluteRatio());
                            }
                        });
                    } else {
                        periodData.forEach((period, data) -> {
                            if (data.absoluteRatio() != null) {
                                peripheralRatios
                                        .computeIfAbsent(period, k -> new ArrayList<>())
                                        .add(data.absoluteRatio());
                            }
                        });
                    }

                    return new ExercisePeriodMaxTableDTO(
                            exercise.getName(),
                            exercise.getId(),
                            periodData
                    );
                })
                .collect(Collectors.toList());

        Map<String, PeriodBig4DTO> big4Data = new LinkedHashMap<>();

        for (Map.Entry<String, List<Double>> entry : big4Ratios.entrySet()) {

            List<Double> ratios = entry.getValue();
            List<Double> weightedRatios = new ArrayList<>(ratios);

            boolean hasRatioAboveSub = ratios.stream()
                    .anyMatch(r -> r >= PCT_SUB);

            if (hasRatioAboveSub) {
                for (int i = 0; i < weightedRatios.size(); i++) {
                    if (weightedRatios.get(i) < PCT_SUB) {
                        weightedRatios.set(i, PCT_SUB);
                    }
                }

                while (weightedRatios.size() < 4) {
                    weightedRatios.add(PCT_SUB);
                }
            } else {
                weightedRatios = new ArrayList<>(
                        List.of(ratios.stream()
                                .mapToDouble(Double::doubleValue)
                                .max()
                                .orElse(0.0))
                );
            }

            weightedRatios.sort(Comparator.reverseOrder());

            double weightedSum = 0;
            int totalWeight = 0;

            for (int i = 0; i < weightedRatios.size(); i++) {
                weightedSum += weightedRatios.get(i) * BIG4_PCT_WEIGHTS[i];
                totalWeight += BIG4_PCT_WEIGHTS[i];
            }

            double average = weightedSum / totalWeight;
            double baseAverage = average;

            long exceedingCount = peripheralRatios
                    .getOrDefault(entry.getKey(), List.of())
                    .stream()
                    .filter(ratio -> ratio > baseAverage)
                    .count();

            average += switch ((int) exceedingCount) {
                case 1 -> PCT_BONUS_1;
                case 2 -> PCT_BONUS_2;
                case 3 -> PCT_BONUS_3;
                default -> 0.0;
            };

            String color = generateStyle(
                    computeAbsoluteColor(average),
                    true
            );

            big4Data.put(
                    entry.getKey(),
                    new PeriodBig4DTO(average, color, null)
            );
        }

        List<Double> sortedBig4Ratios = big4Data.values().stream()
                .map(PeriodBig4DTO::ratio)
                .sorted(Comparator.reverseOrder())
                .toList();

        big4Data = big4Data.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            PeriodBig4DTO data = entry.getValue();

                            int absoluteRanking = (int) sortedBig4Ratios.stream()
                                    .filter(ratio -> ratio > data.ratio())
                                    .count() + 1;

                            return new PeriodBig4DTO(
                                    data.ratio(),
                                    data.color(),
                                    absoluteRanking
                            );
                        },
                        (e1, e2) -> e1,
                        LinkedHashMap::new
                ));

        big4Data = sortByPeriodDesc(big4Data, periodType);

        return new PeriodMaxTableResultDTO(
                table,
                big4Data
        );
    }

    public Map<String, PeriodMaxWithTrendDTO> getPeriodMaxWithTrend(int exerciseId, PeriodType periodType) {
        List<PeriodMaxDTO> periodMaxList = getPeriodMaxList(exerciseId, periodType);

        List<PeriodMaxDTO> filteredMax = periodMaxList.stream()
                .collect(Collectors.toMap(
                        dto -> getPeriodKey(dto, periodType),
                        dto -> dto,
                        (existing, replacement) -> existing
                ))
                .values()
                .stream()
                .sorted(getComparatorForPeriod(periodType))
                .collect(Collectors.toList());

        Double absoluteBest = filteredMax.stream()
                .map(PeriodMaxDTO::maxValue)
                .filter(Objects::nonNull)
                .max(Double::compareTo)
                .orElse(0.0);

        List<Double> sortedAbsoluteRatios = filteredMax.stream()
                .map(dto -> absoluteBest > 0
                        ? dto.maxValue() / absoluteBest
                        : 0.0)
                .sorted(Comparator.reverseOrder())
                .toList();

        Map<String, PeriodMaxWithTrendDTO> result = new LinkedHashMap<>();

        for (int i = 0; i < filteredMax.size(); i++) {
            PeriodMaxDTO current = filteredMax.get(i);

            Double trendRatio = calculateTrendRatioGeneric(
                    filteredMax,
                    i,
                    PeriodMaxDTO::maxValue
            );
            String trendColor = generateStyle(computeTrendColor(trendRatio), true);

            Double absoluteRatio = absoluteBest > 0
                    ? current.maxValue() / absoluteBest
                    : 0.0;
            String absoluteColor = generateStyle(computeAbsoluteColor(absoluteRatio),true);
            int absoluteRanking = (int) sortedAbsoluteRatios.stream()
                    .filter(ratio -> ratio > absoluteRatio)
                    .count() + 1;

            String periodKey = getPeriodKey(current, periodType);

            result.put(
                    periodKey,
                    new PeriodMaxWithTrendDTO(
                            current.maxValue(),
                            current.bodyweight(),
                            current.workoutId(),
                            current.year(),
                            current.semester(),
                            current.quarter(),
                            trendRatio,
                            trendColor,
                            absoluteRatio,
                            absoluteColor,
                            absoluteRanking
                    )
            );
        }

        return sortByPeriodDesc(result, periodType);
    }

    private List<PeriodMaxDTO> getPeriodMaxList(
            int exerciseId,
            PeriodType periodType
    ) {
        return exerciseSetRepository
                .findPeriodMaxList(exerciseId, periodType.name())
                .stream()
                .map(p -> new PeriodMaxDTO(
                        p.getWeight(),
                        p.getBodyWeight(),
                        p.getWorkoutId(),
                        p.getYear(),
                        p.getSemester(),
                        p.getQuarter(),
                        p.getMonthNum()
                ))
                .toList();
    }

    private String getPeriodKey(PeriodMaxDTO dto, PeriodType periodType) {
        return switch (periodType) {
            case YEAR -> String.valueOf(dto.year());
            case SEMESTER -> dto.year() + "-S" + dto.semester();
            case QUARTER -> dto.year() + "-Q" + dto.quarter();
            case MONTH -> "%d-M%02d".formatted(dto.year(), dto.month());
            case WEEK -> throw new UnsupportedOperationException("Période non supportée pour cette fonctionnalité");
        };
    }

    private Comparator<PeriodMaxDTO> getComparatorForPeriod(PeriodType periodType) {
        return switch (periodType) {
            case YEAR -> Comparator.comparing(PeriodMaxDTO::year);
            case SEMESTER -> Comparator.comparing(PeriodMaxDTO::year)
                    .thenComparing(PeriodMaxDTO::semester);
            case QUARTER -> Comparator.comparing(PeriodMaxDTO::year)
                    .thenComparing(PeriodMaxDTO::quarter);
            case MONTH -> Comparator.comparing(PeriodMaxDTO::year)
                    .thenComparing(PeriodMaxDTO::month);
            case WEEK -> throw new UnsupportedOperationException("Période non supportée pour cette fonctionnalité");
        };
    }

    //TABLEAU RECAP DES GROS EXS - RATIO
    public PeriodMaxRatioTableResultDTO getPeriodMaxRatioTableForAllVisible(
            PeriodType periodType
    ) throws IOException {

        List<Exercise> visibleExercises =
                exercisePreferenceService.getVisibleExercises("main");

        Set<Integer> big4Ids = exercisePreferenceService
                .getVisibleExercises("big4")
                .stream()
                .map(Exercise::getId)
                .collect(Collectors.toSet());

        Map<String, List<Double>> big4Ratios = new HashMap<>();
        Map<String, List<Double>> peripheralRatios = new HashMap<>();

        List<ExercisePeriodMaxRatioTableDTO> table =
                visibleExercises.stream()
                        .map(exercise -> {

                            Map<String, PeriodMaxRatioWithTrendDTO> periodData =
                                    getPeriodMaxRatioWithTrend(
                                            exercise.getId(),
                                            periodType
                                    );

                            if (big4Ids.contains(exercise.getId())) {
                                periodData.forEach((period, data) -> {
                                    if (data.absoluteRatio() != null) {
                                        big4Ratios
                                                .computeIfAbsent(period, k -> new ArrayList<>())
                                                .add(data.absoluteRatio());
                                    }
                                });
                            } else {
                                periodData.forEach((period, data) -> {
                                    if (data.absoluteRatio() != null) {
                                        peripheralRatios
                                                .computeIfAbsent(period, k -> new ArrayList<>())
                                                .add(data.absoluteRatio());
                                    }
                                });
                            }

                            return new ExercisePeriodMaxRatioTableDTO(
                                    exercise.getName(),
                                    exercise.getId(),
                                    periodData
                            );
                        })
                        .collect(Collectors.toList());

        Map<String, PeriodBig4DTO> big4Data = new LinkedHashMap<>();

        for (Map.Entry<String, List<Double>> entry : big4Ratios.entrySet()) {

            List<Double> ratios = entry.getValue();

            List<Double> weightedRatios = new ArrayList<>(ratios);

            boolean hasRatioAboveSub = ratios.stream()
                    .anyMatch(r -> r >= PCT_SUB);

            if (hasRatioAboveSub) {
                for (int i = 0; i < weightedRatios.size(); i++) {
                    if (weightedRatios.get(i) < PCT_SUB) {
                        weightedRatios.set(i, PCT_SUB);
                    }
                }
                while (weightedRatios.size() < 4) {
                    weightedRatios.add(PCT_SUB);
                }
            } else if (!weightedRatios.isEmpty()) {
                weightedRatios = new ArrayList<>(
                        List.of(Collections.max(weightedRatios))
                );
            }

            weightedRatios.sort(Comparator.reverseOrder());

            double weightedSum = 0;
            int totalWeight = 0;

            for (int i = 0; i < weightedRatios.size(); i++) {
                weightedSum += weightedRatios.get(i) * BIG4_PCT_WEIGHTS[i];
                totalWeight += BIG4_PCT_WEIGHTS[i];
            }

            double average = weightedSum / totalWeight;
            double baseAverage = average;

            long exceedingCount = peripheralRatios
                    .getOrDefault(entry.getKey(), List.of())
                    .stream()
                    .filter(ratio -> ratio > baseAverage)
                    .count();

            average += switch ((int) exceedingCount) {
                case 1 -> PCT_BONUS_1;
                case 2 -> PCT_BONUS_2;
                case 3 -> PCT_BONUS_3;
                default -> 0.0;
            };

            String color = generateStyle(
                    computeAbsoluteColor(average),
                    true
            );

            big4Data.put(
                    entry.getKey(),
                    new PeriodBig4DTO(average, color, null)
            );
        }

        List<Double> sortedBig4Ratios = big4Data.values().stream()
                .map(PeriodBig4DTO::ratio)
                .sorted(Comparator.reverseOrder())
                .toList();

        big4Data = big4Data.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            PeriodBig4DTO data = entry.getValue();

                            int absoluteRanking = (int) sortedBig4Ratios.stream()
                                    .filter(ratio -> ratio > data.ratio())
                                    .count() + 1;

                            return new PeriodBig4DTO(
                                    data.ratio(),
                                    data.color(),
                                    absoluteRanking
                            );
                        },
                        (e1, e2) -> e1,
                        LinkedHashMap::new
                ));

        big4Data = sortByPeriodDesc(big4Data, periodType);

        return new PeriodMaxRatioTableResultDTO(
                table,
                big4Data
        );
    }

    public Map<String, PeriodMaxRatioWithTrendDTO> getPeriodMaxRatioWithTrend(
            int exerciseId,
            PeriodType periodType
    ) {
        List<PeriodMaxRatioDTO> periodRatios =
                getPeriodMaxRatioList(exerciseId, periodType);

        List<PeriodMaxRatioDTO> filteredRatios = periodRatios.stream()
                .collect(Collectors.toMap(
                        dto -> getPeriodKey(dto, periodType),
                        dto -> dto,
                        (existing, replacement) -> existing
                ))
                .values()
                .stream()
                .sorted(getComparatorForRatioPeriod(periodType))
                .collect(Collectors.toList());

        Double absoluteBest = filteredRatios.stream()
                .map(PeriodMaxRatioDTO::ratio)
                .filter(Objects::nonNull)
                .max(Double::compareTo)
                .orElse(0.0);

        List<Double> sortedAbsoluteRatios = filteredRatios.stream()
                .map(dto -> absoluteBest > 0
                        ? dto.ratio() / absoluteBest
                        : 0.0)
                .sorted(Comparator.reverseOrder())
                .toList();

        Map<String, PeriodMaxRatioWithTrendDTO> result = new LinkedHashMap<>();

        for (int i = 0; i < filteredRatios.size(); i++) {

            PeriodMaxRatioDTO current = filteredRatios.get(i);

            Double trendRatio = calculateTrendRatioGeneric(
                    filteredRatios,
                    i,
                    PeriodMaxRatioDTO::ratio
            );
            String trendColor =
                    generateStyle(computeTrendColor(trendRatio), true);

            Double absoluteRatio = absoluteBest > 0
                    ? current.ratio() / absoluteBest
                    : 0.0;
            String absoluteColor = generateStyle(computeAbsoluteColor(absoluteRatio),true);
            int absoluteRanking = (int) sortedAbsoluteRatios.stream()
                    .filter(ratio -> ratio > absoluteRatio)
                    .count() + 1;

            String periodKey = getPeriodKey(current, periodType);

            result.put(
                    periodKey,
                    new PeriodMaxRatioWithTrendDTO(
                            current.maxValue(),
                            current.bodyweight(),
                            Math.round(current.ratio() * 1000) / 1000.0,
                            current.workoutId(),
                            current.year(),
                            current.semester(),
                            current.quarter(),
                            current.month(),
                            trendRatio,
                            trendColor,
                            absoluteRatio,
                            absoluteColor,
                            absoluteRanking
                    )
            );
        }

        return sortByPeriodDesc(result, periodType);
    }

    private List<PeriodMaxRatioDTO> getPeriodMaxRatioList(
            int exerciseId,
            PeriodType periodType
    ) {
        if (periodType == PeriodType.WEEK) {
            throw new UnsupportedOperationException(
                    "Période non supportée pour cette fonctionnalité"
            );
        }

        return exerciseSetRepository
                .findPeriodMaxRatioList(exerciseId, periodType.name())
                .stream()
                .map(p -> new PeriodMaxRatioDTO(
                        p.getMaxValue(),
                        p.getBodyWeight(),
                        p.getRatio(),
                        p.getWorkoutId(),
                        p.getYear(),
                        p.getSemester(),
                        p.getQuarter(),
                        p.getMonthNum()
                ))
                .toList();
    }

    private String getPeriodKey(PeriodMaxRatioDTO dto, PeriodType periodType) {
        return switch (periodType) {
            case YEAR -> String.valueOf(dto.year());
            case SEMESTER -> dto.year() + "-S" + dto.semester();
            case QUARTER -> dto.year() + "-Q" + dto.quarter();
            case MONTH -> "%d-M%02d".formatted(dto.year(), dto.month());
            case WEEK -> throw new UnsupportedOperationException(
                    "Période non supportée pour cette fonctionnalité"
            );
        };
    }

    private Comparator<PeriodMaxRatioDTO> getComparatorForRatioPeriod(PeriodType periodType) {
        return switch (periodType) {
            case YEAR -> Comparator.comparing(PeriodMaxRatioDTO::year);
            case SEMESTER -> Comparator.comparing(PeriodMaxRatioDTO::year)
                                .thenComparing(PeriodMaxRatioDTO::semester);
            case QUARTER -> Comparator.comparing(PeriodMaxRatioDTO::year)
                                .thenComparing(PeriodMaxRatioDTO::quarter);
            case MONTH -> {
                yield Comparator.comparing(PeriodMaxRatioDTO::year)
                        .thenComparing(PeriodMaxRatioDTO::month);
            }
            case WEEK ->
                    throw new UnsupportedOperationException(
                            "Période non supportée pour cette fonctionnalité"
                    );
        };
    }

    //TABLEAU RECAP DES GROS EXS - 1RMest
    public PeriodMax1RMEstTableResultDTO getPeriodMax1RMEstTableForAllVisible(
            PeriodType periodType
    ) throws IOException {

        List<Exercise> visibleExercises =
                exercisePreferenceService.getVisibleExercises("main");

        Set<Integer> big4Ids = exercisePreferenceService
                .getVisibleExercises("big4")
                .stream()
                .map(Exercise::getId)
                .collect(Collectors.toSet());

        Map<String, List<Double>> big4Ratios = new HashMap<>();
        Map<String, List<Double>> peripheralRatios = new HashMap<>();

        List<ExercisePeriodMax1RMEstTableDTO> table =
                visibleExercises.stream()
                        .map(exercise -> {

                            Map<String, PeriodMax1RMEstWithTrendDTO> periodData =
                                    getPeriodMax1RMEstWithTrend(
                                            exercise.getId(),
                                            periodType
                                    );

                            if (big4Ids.contains(exercise.getId())) {
                                periodData.forEach((period, data) -> {
                                    if (data.absoluteRatio() != null) {
                                        big4Ratios
                                                .computeIfAbsent(period, k -> new ArrayList<>())
                                                .add(data.absoluteRatio());
                                    }
                                });
                            } else {
                                periodData.forEach((period, data) -> {
                                    if (data.absoluteRatio() != null) {
                                        peripheralRatios
                                                .computeIfAbsent(period, k -> new ArrayList<>())
                                                .add(data.absoluteRatio());
                                    }
                                });
                            }

                            return new ExercisePeriodMax1RMEstTableDTO(
                                    exercise.getName(),
                                    exercise.getId(),
                                    periodData
                            );
                        })
                        .collect(Collectors.toList());

        Map<String, PeriodBig4DTO> big4Data = new LinkedHashMap<>();

        for (Map.Entry<String, List<Double>> entry : big4Ratios.entrySet()) {

            List<Double> ratios = entry.getValue();
            List<Double> weightedRatios = new ArrayList<>(ratios);

            boolean hasRatioAboveSub = ratios.stream()
                    .anyMatch(r -> r >= PCT_SUB);

            if (hasRatioAboveSub) {
                for (int i = 0; i < weightedRatios.size(); i++) {
                    if (weightedRatios.get(i) < PCT_SUB) {
                        weightedRatios.set(i, PCT_SUB);
                    }
                }

                while (weightedRatios.size() < 4) {
                    weightedRatios.add(PCT_SUB);
                }
            } else if (!weightedRatios.isEmpty()) {
                weightedRatios = new ArrayList<>(
                        List.of(Collections.max(weightedRatios))
                );
            }

            weightedRatios.sort(Comparator.reverseOrder());

            double weightedSum = 0;
            int totalWeight = 0;

            for (int i = 0; i < weightedRatios.size(); i++) {
                weightedSum += weightedRatios.get(i) * BIG4_PCT_WEIGHTS[i];
                totalWeight += BIG4_PCT_WEIGHTS[i];
            }

            double average = weightedSum / totalWeight;
            double baseAverage = average;

            long exceedingCount = peripheralRatios
                    .getOrDefault(entry.getKey(), List.of())
                    .stream()
                    .filter(ratio -> ratio > baseAverage)
                    .count();

            average += switch ((int) exceedingCount) {
                case 1 -> PCT_BONUS_1;
                case 2 -> PCT_BONUS_2;
                case 3 -> PCT_BONUS_3;
                default -> 0.0;
            };

            String color = generateStyle(
                    computeAbsoluteColor(average),
                    true
            );

            big4Data.put(
                    entry.getKey(),
                    new PeriodBig4DTO(average, color, null)
            );
        }

        List<Double> sortedBig4Ratios = big4Data.values().stream()
                .map(PeriodBig4DTO::ratio)
                .sorted(Comparator.reverseOrder())
                .toList();

        big4Data = big4Data.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            PeriodBig4DTO data = entry.getValue();

                            int absoluteRanking = (int) sortedBig4Ratios.stream()
                                    .filter(ratio -> ratio > data.ratio())
                                    .count() + 1;

                            return new PeriodBig4DTO(
                                    data.ratio(),
                                    data.color(),
                                    absoluteRanking
                            );
                        },
                        (e1, e2) -> e1,
                        LinkedHashMap::new
                ));

        big4Data = sortByPeriodDesc(big4Data, periodType);

        return new PeriodMax1RMEstTableResultDTO(
                table,
                big4Data
        );
    }

    public Map<String, PeriodMax1RMEstWithTrendDTO> getPeriodMax1RMEstWithTrend(
            int exerciseId,
            PeriodType periodType
    ) {

        List<PeriodMax1RMEstDTO> periodMaxs =
                getPeriodMax1RMEstList(exerciseId, periodType);

        List<PeriodMax1RMEstDTO> filteredMaxs = periodMaxs.stream()
                .collect(Collectors.toMap(
                        dto -> getPeriodKey(dto, periodType),
                        dto -> dto,
                        (existing, replacement) -> existing
                ))
                .values()
                .stream()
                .sorted(getComparatorFor1RMEstPeriod(periodType))
                .collect(Collectors.toList());

        Double absoluteBest = filteredMaxs.stream()
                .map(PeriodMax1RMEstDTO::estimated1RM)
                .filter(Objects::nonNull)
                .max(Double::compareTo)
                .orElse(0.0);

        List<Double> sortedAbsoluteRatios = filteredMaxs.stream()
                .map(dto -> absoluteBest > 0
                        ? dto.estimated1RM() / absoluteBest
                        : 0.0)
                .sorted(Comparator.reverseOrder())
                .toList();

        Map<String, PeriodMax1RMEstWithTrendDTO> result = new LinkedHashMap<>();

        for (int i = 0; i < filteredMaxs.size(); i++) {

            PeriodMax1RMEstDTO current = filteredMaxs.get(i);

            Double trendRatio = calculateTrendRatioGeneric(
                    filteredMaxs,
                    i,
                    PeriodMax1RMEstDTO::estimated1RM
            );

            String trendColor =
                    generateStyle(computeTrendColor(trendRatio), true);

            Double absoluteRatio = absoluteBest > 0
                    ? current.estimated1RM() / absoluteBest
                    : 0.0;

            String absoluteColor =
                    generateStyle(computeAbsoluteColor(absoluteRatio), true);

            int absoluteRanking = (int) sortedAbsoluteRatios.stream()
                    .filter(ratio -> ratio > absoluteRatio)
                    .count() + 1;

            String periodKey = getPeriodKey(current, periodType);

            result.put(
                    periodKey,
                    new PeriodMax1RMEstWithTrendDTO(
                            current.maxValue(),
                            current.nbReps(),
                            current.bodyweight(),
                            Math.round(current.estimated1RM() * 1000) / 1000.0,
                            current.workoutId(),
                            current.year(),
                            current.semester(),
                            current.quarter(),
                            current.month(),
                            trendRatio,
                            trendColor,
                            absoluteRatio,
                            absoluteColor,
                            absoluteRanking
                    )
            );
        }

        return sortByPeriodDesc(result, periodType);
    }

    private List<PeriodMax1RMEstDTO> getPeriodMax1RMEstList(
            int exerciseId,
            PeriodType periodType
    ) {

        List<ExerciseSetFor1RMCalcDTO> allSets =
                exerciseSetRepository.findAllSetsFor1RMCalc(exerciseId);

        Map<String, ExerciseSetFor1RMCalcDTO> bestPerPeriod =
                allSets.stream()
                        .collect(Collectors.groupingBy(
                                set -> getPeriodKey(set, periodType),
                                Collectors.collectingAndThen(
                                        Collectors.maxBy(
                                                Comparator.comparingDouble(
                                                        s -> calculateOneRepMax(
                                                                s.reps(),
                                                                s.weight()
                                                        )
                                                )
                                        ),
                                        Optional::get
                                )
                        ));

        return bestPerPeriod.entrySet().stream()
                .map(entry -> {

                    ExerciseSetFor1RMCalcDTO set = entry.getValue();

                    int year = set.date().getYear();
                    int month = set.date().getMonthValue();

                    int semester = (month - 1) / 6 + 1;
                    int quarter = (month - 1) / 3 + 1;

                    double est1RM = calculateOneRepMax(
                            set.reps(),
                            set.weight()
                    );

                    return new PeriodMax1RMEstDTO(
                            set.weight(),
                            set.reps(),
                            set.bodyWeight(),
                            est1RM,
                            set.workoutId(),
                            year,
                            semester,
                            quarter,
                            month
                    );
                })
                .sorted(getComparatorFor1RMEstPeriod(periodType))
                .collect(Collectors.toList());
    }

    private String getPeriodKey(
            PeriodMax1RMEstDTO dto,
            PeriodType periodType
    ) {
        return switch (periodType) {
            case YEAR -> String.valueOf(dto.year());
            case SEMESTER -> dto.year() + "-S" + dto.semester();
            case QUARTER -> dto.year() + "-Q" + dto.quarter();
            case MONTH -> "%d-M%02d".formatted(dto.year(), dto.month());
            case WEEK -> throw new UnsupportedOperationException(
                    "Période non supportée pour cette fonctionnalité"
            );
        };
    }

    private String getPeriodKey(
            ExerciseSetFor1RMCalcDTO set,
            PeriodType periodType
    ) {
        int year = set.date().getYear();
        int month = set.date().getMonthValue();

        return switch (periodType) {
            case YEAR -> String.valueOf(year);
            case SEMESTER -> year + "-S" + ((month - 1) / 6 + 1);
            case QUARTER -> year + "-Q" + ((month - 1) / 3 + 1);
            case MONTH -> "%d-M%02d".formatted(year, month);
            case WEEK -> throw new UnsupportedOperationException(
                    "Période non supportée pour cette fonctionnalité"
            );
        };
    }

    private Comparator<PeriodMax1RMEstDTO> getComparatorFor1RMEstPeriod(
            PeriodType periodType
    ) {
        return switch (periodType) {
            case YEAR -> Comparator.comparing(PeriodMax1RMEstDTO::year);

            case SEMESTER -> Comparator.comparing(PeriodMax1RMEstDTO::year)
                    .thenComparing(PeriodMax1RMEstDTO::semester);

            case QUARTER -> Comparator.comparing(PeriodMax1RMEstDTO::year)
                    .thenComparing(PeriodMax1RMEstDTO::quarter);

            case MONTH -> Comparator.comparing(PeriodMax1RMEstDTO::year)
                    .thenComparing(PeriodMax1RMEstDTO::month);

            case WEEK -> throw new UnsupportedOperationException(
                    "Période non supportée pour cette fonctionnalité"
            );
        };
    }

    private <T> Map<String, T> sortByPeriodDesc(
            Map<String, T> map,
            PeriodType periodType) {

        return map.entrySet().stream()
                .sorted((e1, e2) -> {
                    String[] parts1 = e1.getKey().split("-");
                    String[] parts2 = e2.getKey().split("-");

                    int yearCompare = Integer.compare(
                            Integer.parseInt(parts2[0]),
                            Integer.parseInt(parts1[0])
                    );

                    if (yearCompare != 0) return yearCompare;

                    // Si même année, comparer la sous-période
                    if (parts1.length > 1 && parts2.length > 1) {
                        return Integer.compare(
                                getPeriodValue(parts2[1]),
                                getPeriodValue(parts1[1])
                        );
                    }

                    return 0;
                })
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (e1, e2) -> e1,
                        LinkedHashMap::new
                ));
    }

    private int getPeriodValue(String periodStr) {
        if (periodStr.startsWith("S")) return Integer.parseInt(periodStr.substring(1));
        if (periodStr.startsWith("Q")) return Integer.parseInt(periodStr.substring(1));
        if (periodStr.startsWith("M")) return Integer.parseInt(periodStr.substring(1));
        if (periodStr.startsWith("W")) return Integer.parseInt(periodStr.substring(1));
        return Integer.parseInt(periodStr);
    }

    private String computeTrendColor(Double trendRatio) {
        if (trendRatio == null) return "";

        // Cas spécial pour -1 (données manquantes)
        if (trendRatio == -1.0) {
            return "hsl(55, 70%, 91%)"; //jaune pâle
        }

        if (trendRatio == 1.0) {
            return "hsl(60, 70%, 80%)"; // jaune doux
        }

        boolean isPositive = trendRatio >= 1;
        double hue = isPositive ? 130 : 0; // vert clair / rouge
        double saturation;
        double lightness;
        double diff = Math.abs(trendRatio - 1);

        // ---- Calcul de l’intensité (0 → 1.2 environ) ----
        double intensity;
        if (diff < 0.01) {
            intensity = diff * 20;            // 0 → 0.2
        } else if (diff < 0.1) {
            intensity = 0.25 + (diff - 0.01) * (0.8 / 0.09); // ≈ 0.2 → 1.0
        } else {
            intensity = 1.0 + (diff - 0.1) * 0.2; // monte légèrement au-dessus
        }
        intensity = Math.min(intensity, 1.2);

        if (isPositive) {
            if (diff <= 0.03) {
                hue = 75 + diff * 1200; // vert jaune
                saturation = 78 + intensity * 8;
                lightness = 80 - intensity * 10;
            }
            else if (diff <= 0.1) {
                hue = 118 + (diff - 0.03) * 170; // vert
                saturation = 55 + intensity * 18;
                lightness = 90 - intensity * 28;
            }
            else {
                hue = 135 - Math.min((diff - 0.1) * 50, 5); // vert sapin
                saturation = 60 - (diff - 0.1) * 50;
                lightness = 55 - (diff - 0.1) * 30;
            }
        } else {
            if (diff <= 0.03) {
                hue = 51 - diff * 660; // jaune orange
                saturation = 82 + intensity * 6;
                lightness = 80 - intensity * 10;
            }
            else if (diff <= 0.1) {
                hue = 29 - (diff - 0.03) * 290;
                saturation = 62 + intensity * 16;
                lightness = 86 - intensity * 30;
            }
            else {
                hue = 7 - (diff-0.1)*30; // rouge
                saturation = 50 + intensity * 12;
                lightness = 68 - intensity * 14;
            }
        }

        saturation = clampValue(saturation, 50,85);
        lightness = clampValue(lightness, 45, 85);

        return String.format("hsl(%.0f, %.0f%%, %.0f%%)", hue, saturation, lightness);
    }

    private String computeAbsoluteColor(Double absoluteRatio) {
        if (absoluteRatio == null) return "";

        double hue;
        double saturation;
        double lightness;

        if (absoluteRatio >= 0.98) {
            // 98 → 100 % : vert sapin sobre
            double intensity = (absoluteRatio - 0.98) / 0.02;

            hue = 140 + intensity * 5;
            saturation = 35 + intensity * 10;
            lightness = 32 - intensity * 7;

        } else if (absoluteRatio >= 0.95) {
            // 95 → 98 % : vert → vert sapin
            double intensity = (absoluteRatio - 0.95) / 0.03;

            hue = 125 + intensity * 15;
            saturation = 62 + intensity * 10;
            lightness = 64 - intensity * 25;

        } else if (absoluteRatio >= 0.90) {
            // 90 → 95 % : vert-jaune → vert
            double intensity = (absoluteRatio - 0.90) / 0.05;

            hue = 85 + intensity * 40;
            saturation = 60 + intensity * 2;
            lightness = 72 - intensity * 8;

        } else if (absoluteRatio >= 0.80) {
            // 80 → 90 % : jaune → vert-jaune
            double intensity = (absoluteRatio - 0.80) / 0.10;

            hue = 55 + intensity * 30;
            saturation = 64 + intensity * 2;
            lightness = 76 - intensity * 4;

        } else if (absoluteRatio >= 0.70) {
            // 70 → 80 % : orange → jaune
            double intensity = (absoluteRatio - 0.70) / 0.10;

            hue = 25 + intensity * 30;
            saturation = 68 + intensity * 3;
            lightness = 66 + intensity * 9;

        } else if (absoluteRatio >= 0.60) {
            // 60 → 70 % : rouge discret
            double intensity = (absoluteRatio - 0.60) / 0.10;

            hue = 5;
            saturation = 35 + intensity * 5;
            lightness = 68 + intensity * 6;

        } else if (absoluteRatio >= 0.50) {
            // 50 → 60 % : grenat → rouge discret
            double intensity = (absoluteRatio - 0.50) / 0.10;

            hue = 340 + intensity * 25;
            saturation = 38 + intensity * 5;
            lightness = 58 + intensity * 8;

        } else {
            // < 50 % : prune → grenat discret
            double intensity = Math.min(absoluteRatio / 0.50, 1.0);

            hue = 315 + intensity * 25;
            saturation = 38 + intensity * 5;
            lightness = 55 + intensity * 7;
        }

        saturation = clampValue(saturation, 50, 80);
        lightness = clampValue(lightness, 48, 85);

        return String.format(
                "hsl(%.0f, %.0f%%, %.0f%%)",
                hue,
                saturation,
                lightness
        );
    }

    private double clampValue(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private String generateStyle(String baseColor, boolean withGradient) {
        if (baseColor == null || baseColor.isEmpty()) return "";

        if (baseColor.equals("hsl(43, 90%, 58%)")) {
            return "background: linear-gradient(" +
                    "125deg, " +
                    "hsl(43, 90%, 58%) 0%, " +
                    "hsl(43, 90%, 58%) 35%, " +
                    "hsl(30, 45%, 25%) 100%" +
                    ");";
        }

        if (!withGradient) {
            return String.format("background-color: %s;", baseColor);
        }

        String[] parts = baseColor.replace("hsl(", "").replace(")", "").split(",");
        double hue = Double.parseDouble(parts[0].trim());
        double saturation = Double.parseDouble(parts[1].replace("%", "").trim());
        double lightness = Double.parseDouble(parts[2].replace("%", "").trim());

        double lighterLightness;
        double lighterSaturation;

        lighterLightness = Math.min(lightness + 35, 90);
        lighterSaturation = Math.max(saturation * 0.45, 12);

        String lighterColor = String.format("hsl(%.0f, %.0f%%, %.0f%%)",
                hue, lighterSaturation, lighterLightness);

        return String.format(
                "background: linear-gradient(125deg, %s 0%%, %s 35%%, %s 100%%);",
                baseColor, baseColor, lighterColor);
    }

    private <T> Double calculateTrendRatioGeneric(List<T> data, int currentIndex, Function<T, Double> valueExtractor) {
        T current = data.get(currentIndex);
        Double currentValue = valueExtractor.apply(current);

        for (int i = currentIndex - 1; i >= 0; i--) {
            T previous = data.get(i);
            Double prevValue = valueExtractor.apply(previous);

            if (prevValue != null && prevValue > 0) {
                double ratio = currentValue / prevValue;
                return Math.round(ratio * 1000.0) / 1000.0;
            }
        }

        return -1.0;
    }

    private <T> Map<String, T> sortByPeriodDesc(Map<String, T> map) {
        return map.entrySet().stream()
                .sorted((e1, e2) -> {
                    String key1 = e1.getKey();
                    String key2 = e2.getKey();

                    int year1 = extractYearFromKey(key1);
                    int year2 = extractYearFromKey(key2);

                    int yearCompare = Integer.compare(year2, year1);
                    if (yearCompare != 0) {
                        return yearCompare;
                    }

                    int subPeriod1 = extractSubPeriodValue(key1);
                    int subPeriod2 = extractSubPeriodValue(key2);
                    return Integer.compare(subPeriod2, subPeriod1); // ordre décroissant
                })
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
    }

    private int extractYearFromKey(String key) {
        try {
            if (key.contains("-")) {
                return Integer.parseInt(key.split("-")[0]);
            } else {
                return Integer.parseInt(key);
            }
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int extractSubPeriodValue(String key) {
        try {
            if (key.contains("-")) {
                String subPeriod = key.split("-")[1];
                if (subPeriod.startsWith("S") || subPeriod.startsWith("Q") ||
                        subPeriod.startsWith("M") || subPeriod.startsWith("W")) {
                    return Integer.parseInt(subPeriod.substring(1));
                }
                return Integer.parseInt(subPeriod);
            }
            return 0; // Pas de sous-période pour YEAR
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /* STATS VOLUME */
    public List<ExerciseStatCountBasicDTO> getBasicCountsForAllExercises() throws IOException {
        List<ExerciseStatCountBasicDTO> allStats = exerciseSetRepository.getBasicCountsForAllExercises();
        List<ExercisePreferenceDTO> preferences = exercisePreferenceService.getDefaultPreferenceDTOs();

        Map<Integer, Integer> exerciseOrder = preferences.stream()
                .collect(Collectors.toMap(
                        ExercisePreferenceDTO::exerciseId,
                        ExercisePreferenceDTO::order
                ));

        return allStats.stream()
                .filter(dto -> exerciseOrder.containsKey(dto.exerciseId()))
                .sorted(Comparator.comparing(dto -> exerciseOrder.get(dto.exerciseId())))
                .collect(Collectors.toList());
    }

    public List<ExerciseStatCountWeightDTO> getBasicCountsForWeightExercises() throws IOException {
        List<ExerciseStatCountWeightDTO> allStats = exerciseSetRepository.getBasicCountsForWeightExercises();
        List<ExercisePreferenceDTO> preferences = exercisePreferenceService.getDefaultPreferenceDTOs();

        Map<Integer, Integer> exerciseOrder = preferences.stream()
                .collect(Collectors.toMap(
                        ExercisePreferenceDTO::exerciseId,
                        ExercisePreferenceDTO::order
                ));

        return allStats.stream()
                .filter(dto -> exerciseOrder.containsKey(dto.exerciseId()))
                .sorted(Comparator.comparing(dto -> exerciseOrder.get(dto.exerciseId())))
                .collect(Collectors.toList());
    }

    public List<ExerciseStatCountWeightYearlyDTO> getYearlyBasicCountsForWeightExercises() throws IOException {

        int currentYear = Year.now().getValue();
        String currentYearKey = String.valueOf(currentYear);
        String previousYearKey = String.valueOf(currentYear - 1);

        List<ExerciseStatCountWeightDTO> yearlyStats =
                exerciseSetRepository.getYearlyBasicCountsForWeightExercises();

        List<ExerciseStatCountWeightDTO> globalStats =
                exerciseSetRepository.getBasicCountsForWeightExercises();

        Map<Integer, String> exerciseNames = new HashMap<>();
        Map<Integer, Map<String, YearlyStatCount>> exerciseYearlyMap = new HashMap<>();

        for (ExerciseStatCountWeightDTO dto : yearlyStats) {
            exerciseNames.put(dto.exerciseId(), dto.exerciseName());

            String yearKey = dto.year() == null
                    ? "null"
                    : String.valueOf(dto.year());

            exerciseYearlyMap
                    .computeIfAbsent(dto.exerciseId(), k -> new HashMap<>())
                    .put(yearKey, new YearlyStatCount(
                            dto.setsCount(),
                            dto.repsCount(),
                            dto.weightTotal()
                    ));
        }

        for (ExerciseStatCountWeightDTO dto : globalStats) {
            exerciseNames.putIfAbsent(dto.exerciseId(), dto.exerciseName());

            exerciseYearlyMap
                    .computeIfAbsent(dto.exerciseId(), k -> new HashMap<>())
                    .put("TOTAL", new YearlyStatCount(
                            dto.setsCount(),
                            dto.repsCount(),
                            dto.weightTotal()
                    ));
        }

        Comparator<ExerciseStatCountWeightYearlyDTO> comparator =
                Comparator
                        .comparingLong(
                                (ExerciseStatCountWeightYearlyDTO dto) ->
                                        getSets(dto.statsByYear(), currentYearKey)
                        )
                        .thenComparingLong(
                                (ExerciseStatCountWeightYearlyDTO dto) ->
                                        getSets(dto.statsByYear(), previousYearKey)
                        )
                        .thenComparingLong(
                                (ExerciseStatCountWeightYearlyDTO dto) ->
                                        getSets(dto.statsByYear(), "TOTAL")
                        )
                        .thenComparing(ExerciseStatCountWeightYearlyDTO::exerciseName)
                        .reversed();

        return exercisePreferenceService.getDefaultPreferenceDTOs().stream()
                .map(pref -> {
                    Map<String, YearlyStatCount> yearMap =
                            exerciseYearlyMap.get(pref.exerciseId());

                    if (yearMap == null) return null;

                    Map<String, YearlyStatCount> sortedYearMap =
                            sortYearMap(yearMap);

                    return new ExerciseStatCountWeightYearlyDTO(
                            pref.exerciseId(),
                            exerciseNames.get(pref.exerciseId()),
                            sortedYearMap
                    );
                })
                .filter(Objects::nonNull)
                .sorted(comparator)
                .toList();
    }

    private static Map<String, YearlyStatCount> sortYearMap(
            Map<String, YearlyStatCount> yearMap
    ) {
        return yearMap.entrySet().stream()
                .sorted((a, b) -> {
                    if ("TOTAL".equals(a.getKey())) return -1;
                    if ("TOTAL".equals(b.getKey())) return 1;

                    try {
                        return Integer.compare(
                                Integer.parseInt(b.getKey()),
                                Integer.parseInt(a.getKey())
                        );
                    } catch (NumberFormatException e) {
                        return a.getKey().compareTo(b.getKey());
                    }
                })
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
    }

    private static long getSets(
            Map<String, YearlyStatCount> map,
            String key
    ) {
        YearlyStatCount stat = map.get(key);
        return stat == null || stat.setsCount() == null
                ? 0L
                : stat.setsCount();
    }


    public List<TopFreeWeightSetsItemDTO> getTopFreeWeightRecords(
            int exerciseId,
            int limit
    ) {
        List<TopFreeWeightSetsItemDTO> topFreeWeightSetsItem = exerciseSetRepository.findTopFreeWeightRecords(
                exerciseId,
                PageRequest.of(0, limit)
        );
        log.info("TOP FWS: {}", topFreeWeightSetsItem);
        return topFreeWeightSetsItem;
    }
}
