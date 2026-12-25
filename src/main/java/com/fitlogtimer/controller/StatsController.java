package com.fitlogtimer.controller;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

import com.fitlogtimer.constants.ExerciseSetType;
import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateDTO;
import com.fitlogtimer.dto.ExerciseSetWithBodyWeightAndDateFor1RMDTO;
import com.fitlogtimer.dto.stats.YearlyBestRatioFor1RMWithColorDTO;
import com.fitlogtimer.dto.stats.YearlyBestRatioWithColorDTO;
import com.fitlogtimer.dto.stats.*;
import com.fitlogtimer.enums.PeriodType;
import com.fitlogtimer.model.Exercise;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import com.fitlogtimer.service.ExerciseService;
import com.fitlogtimer.service.StatsService;

import lombok.extern.slf4j.Slf4j;

@Controller
@RequestMapping("/stats")
@Slf4j
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;

    private final ExerciseService exerciseService;

    @GetMapping("/maxsByReps/{exerciseId}")
    public String showMaxsByExercise(@PathVariable int exerciseId, Model model) {
        Exercise exercise = exerciseService.getById(exerciseId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Exercise not found: " + exerciseId));
        String exerciseName = exercise.getName();
        String exerciseType = exercise.getType();

        double personalBest1RM = statsService.get1RMbase(exerciseId);
        MaxsByRepsDTO personalBests = statsService.mapFilteredMaxWeightsByReps(exerciseId);
        Map<Integer, MaxsByRepsDTO> bestsByYear = statsService.mapFilteredMaxWeightsByRepsForAllYears(exerciseId);
        List<CombinedMultiYearDTO> combinedMaxs = statsService.mergeMultiYearMaxsByReps(personalBests, bestsByYear, personalBest1RM);

        ExerciseSetWithBodyWeightAndDateDTO maxRatioSet = statsService.getTopMaxRatioSet(exerciseId);
        Map<Integer, YearlyBestRatioWithColorDTO> yearlyMaxRatioSets = statsService.getTopMaxRatioSetByYears(exerciseId);
        ExerciseSetWithBodyWeightAndDateFor1RMDTO maxRatio1RMSet = statsService.getTop1RMRatioSet(exerciseId);
        Map<Integer, YearlyBestRatioFor1RMWithColorDTO> yearlyMaxRatio1RMSets = statsService.getTop1RMRatioSetByYears(exerciseId);

        List<Integer> allYears = bestsByYear.keySet().stream().sorted(Comparator.reverseOrder()).toList();

        log.info("*** combinedMaxs: {}", combinedMaxs);
        log.info("*** yearlyMaxRatioSets: {}", yearlyMaxRatioSets);
        log.info("*** yearlyMaxRatio1RMSets: {}", yearlyMaxRatio1RMSets);

        if (!Objects.equals(exerciseType, ExerciseSetType.FREE_WEIGHT)) {
            Map<Integer, MaxWithDateDTO> yearlyMaxRecords = statsService.getYearlyMaxRecords(exerciseId, exerciseType);
            log.info("*** yearlyMaxRecords: {}", yearlyMaxRecords);
            CombinedSimpleMultiYearDTO simpleMaxs = statsService.mergeSimpleMultiYearMaxs(yearlyMaxRecords);
            log.info("*** simpleMaxs: {}", simpleMaxs);
            model.addAttribute("simpleMaxs", simpleMaxs);
        }

        model.addAttribute("exerciseName", exerciseName);
        model.addAttribute("combinedMaxs", combinedMaxs);
        model.addAttribute("maxRatioSet", maxRatioSet);
        model.addAttribute("yearlyMaxRatioSets", yearlyMaxRatioSets);
        model.addAttribute("maxRatio1RMSet", maxRatio1RMSet);
        model.addAttribute("yearlyMaxRatio1RMSets", yearlyMaxRatio1RMSets);
        model.addAttribute("allYears", allYears);
        model.addAttribute("exercise_id", exerciseId);
        model.addAttribute("exercise_type", exerciseType);

        return "maxs-by-reps";
    }

    @GetMapping("/recordHistory/{exerciseId}")
    public String showRecordHistory(@PathVariable int exerciseId, Model model){

        String exerciseName = exerciseService.getById(exerciseId).get().getName();
        String exerciseType = exerciseService.getById(exerciseId).get().getType();

        List<RecordHistoryItemDTO> recordHistory = statsService.getMinimalRecordHistory(exerciseId);
        List<TopFreeWeightSetsItemDTO> topFreeWeightSets = statsService.getTopFreeWeightRecords(exerciseId,20);

        List<RecordHistoryItemDTO> ratioRecordHistory = statsService.getMinimalRatioRecordHistory(exerciseId);

        model.addAttribute("exerciseName", exerciseName);
        model.addAttribute("recordHistory", recordHistory);
        model.addAttribute("ratioRecordHistory", ratioRecordHistory);
        model.addAttribute("topFreeWeightSets", topFreeWeightSets);
        model.addAttribute("exercise_id", exerciseId);
        model.addAttribute("exercise_type", exerciseType);
        model.addAttribute("FREE_WEIGHT_TYPE", ExerciseSetType.FREE_WEIGHT);
        model.addAttribute("ISOMETRIC_TYPE", ExerciseSetType.ISOMETRIC);
        model.addAttribute("BODYWEIGHT_TYPE", ExerciseSetType.BODYWEIGHT);

        log.info(model.toString());
        return "record-history";
    }

    @GetMapping("/recordHistoryPlus/{exerciseId}")
    public String showMinimalRecordHistory(@PathVariable int exerciseId, Model model){

        String exerciseName = exerciseService.getById(exerciseId).get().getName();
        String exerciseType = exerciseService.getById(exerciseId).get().getType();

        List<RecordHistoryItemDTO> recordHistory = statsService.getRecordHistory(exerciseId);
        List<RecordHistoryItemDTO> ratioRecordHistory = statsService.getRatioRecordHistory(exerciseId);

        log.info("******* ratio record history: {}", ratioRecordHistory);

        model.addAttribute("exerciseName", exerciseName);
        model.addAttribute("recordHistory", recordHistory);
        model.addAttribute("ratioRecordHistory", ratioRecordHistory);
        model.addAttribute("exercise_id", exerciseId);
        model.addAttribute("exercise_type", exerciseType);
        model.addAttribute("FREE_WEIGHT_TYPE", ExerciseSetType.FREE_WEIGHT);
        model.addAttribute("ISOMETRIC_TYPE", ExerciseSetType.ISOMETRIC);
        model.addAttribute("BODYWEIGHT_TYPE", ExerciseSetType.BODYWEIGHT);

        return "record-history";
    }

    @GetMapping("/mainHistory")
    public String getMainHistory(Model model) throws IOException {

        PeriodMaxTableResultDTO result =
                statsService.getPeriodMaxTableForAllVisible(PeriodType.YEAR);
        List<ExercisePeriodMaxTableDTO> table = result.table();
        Map<String, PeriodBig4DTO> big4Data = result.big4Data();

        PeriodMaxRatioTableResultDTO ratioResult =
                statsService.getPeriodMaxRatioTableForAllVisible(PeriodType.YEAR);
        List<ExercisePeriodMaxRatioTableDTO> ratioTable = ratioResult.table();
        Map<String, PeriodBig4DTO> ratioBig4Data = ratioResult.big4Data();

        PeriodMax1RMEstTableResultDTO est1RMResult =
                statsService.getPeriodMax1RMEstTableForAllVisible(PeriodType.YEAR);
        List<ExercisePeriodMax1RMEstTableDTO> est1RMTable = est1RMResult.table();
        Map<String, PeriodBig4DTO> est1RMBig4Data = est1RMResult.big4Data();

        Set<String> allYears = table.stream()
                .flatMap(dto -> dto.periodData().keySet().stream())
                .sorted(Comparator.reverseOrder())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        model.addAttribute("table", table);
        model.addAttribute("big4Data", big4Data);
        model.addAttribute("ratioTable", ratioTable);
        model.addAttribute("ratioBig4Data", ratioBig4Data);
        model.addAttribute("est1RMTable", est1RMTable);
        model.addAttribute("est1RMBig4Data", est1RMBig4Data);
        model.addAttribute("allPeriods", allYears);
        model.addAttribute("periodType", "YEAR");

        return "main-history";
    }

    @GetMapping("/mainHistory/{period}")
    public String getMainHistoryPeriod(@PathVariable String period, Model model) throws IOException {
        PeriodType periodType = PeriodType.valueOf(period.toUpperCase());

        PeriodMaxTableResultDTO result = statsService.getPeriodMaxTableForAllVisible(periodType);

        List<ExercisePeriodMaxTableDTO> table = result.table();

        Set<String> allPeriods = table.stream()
                .flatMap(dto -> dto.periodData().keySet().stream())
                .sorted(Comparator.reverseOrder())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        model.addAttribute("table", table);
        model.addAttribute("big4Data", result.big4Data());
        model.addAttribute("allPeriods", allPeriods);
        model.addAttribute("periodType", period.toUpperCase());

        if (periodType != PeriodType.MONTH) {
            PeriodMaxRatioTableResultDTO ratioResult = statsService.getPeriodMaxRatioTableForAllVisible(periodType);
            List<ExercisePeriodMaxRatioTableDTO> ratioTable = ratioResult.table();
            Map<String, PeriodBig4DTO> ratioBig4Data = ratioResult.big4Data();
            model.addAttribute("ratioTable", ratioTable);
            model.addAttribute("ratioBig4Data", ratioBig4Data);

            PeriodMax1RMEstTableResultDTO est1RMResult = statsService.getPeriodMax1RMEstTableForAllVisible(periodType);
            List<ExercisePeriodMax1RMEstTableDTO> est1RMTable = est1RMResult.table();
            Map<String, PeriodBig4DTO> est1RMBig4Data = est1RMResult.big4Data();
            model.addAttribute("est1RMTable", est1RMTable);
            model.addAttribute("est1RMBig4Data", est1RMBig4Data);
        }

        return "main-history";
    }

    @GetMapping("/mainHistory/{period}/ratios")
    public String getMainHistoryRatios(@PathVariable String period,Model model) throws IOException {

        PeriodType periodType = PeriodType.valueOf(period.toUpperCase());

        PeriodMaxRatioTableResultDTO ratioResult = statsService.getPeriodMaxRatioTableForAllVisible(periodType);
        List<ExercisePeriodMaxRatioTableDTO> ratioTable = ratioResult.table();
        Map<String, PeriodBig4DTO> ratioBig4Data = ratioResult.big4Data();

        Set<String> allPeriods = ratioTable.stream()
                .flatMap(dto -> dto.periodData().keySet().stream())
                .sorted(Comparator.reverseOrder())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        model.addAttribute("ratioTable", ratioTable);
        model.addAttribute("ratioBig4Data", ratioBig4Data);
        model.addAttribute("allPeriods", allPeriods);
        model.addAttribute("periodType", period.toUpperCase());

        return "main-history";
    }

    @GetMapping("/mainHistory/{period}/est1RMs")
    public String getMainHistory1RMEsts(@PathVariable String period,Model model) throws IOException {

        PeriodType periodType = PeriodType.valueOf(period.toUpperCase());

        PeriodMax1RMEstTableResultDTO est1RMResult = statsService.getPeriodMax1RMEstTableForAllVisible(periodType);
        List<ExercisePeriodMax1RMEstTableDTO> est1RMTable = est1RMResult.table();
        Map<String, PeriodBig4DTO> est1RMBig4Data = est1RMResult.big4Data();

        Set<String> allPeriods = est1RMTable.stream()
                .flatMap(dto -> dto.periodData().keySet().stream())
                .sorted(Comparator.reverseOrder())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        model.addAttribute("est1RMTable", est1RMTable);
        model.addAttribute("est1RMBig4Data", est1RMBig4Data);
        model.addAttribute("allPeriods", allPeriods);
        model.addAttribute("periodType", period.toUpperCase());

        return "main-history";
    }

}
