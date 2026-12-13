package com.fitlogtimer.service;

import java.io.IOException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fitlogtimer.dto.update.ExerciseUpdateDTO;
import com.fitlogtimer.enums.Family;
import com.fitlogtimer.model.preference.ExerciseListPreference;
import com.fitlogtimer.model.preference.ExercisePreference;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.fitlogtimer.constants.ExerciseSetType;
import com.fitlogtimer.dto.create.ExerciseCreateDTO;
import com.fitlogtimer.dto.listitem.ExerciseListItemDTO;
import com.fitlogtimer.exception.NotFoundException;
import com.fitlogtimer.mapper.ExerciseMapper;
import com.fitlogtimer.model.Exercise;
import com.fitlogtimer.repository.ExerciseRepository;

import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@AllArgsConstructor
public class ExerciseService {

    private final ExerciseRepository exerciseRepository;

    private final ExerciseMapper exerciseMapper;

    private final StatsService statsService;

    private final ExercisePreferenceService exercisePreferenceService;

    @Transactional
    public Exercise createExercise(ExerciseCreateDTO exerciseCreateDTO) throws IOException {
        log.info("exerciseCreateDTO: {}",exerciseCreateDTO.toString());
        Exercise exercise = exerciseRepository.save(exerciseMapper.toEntity(exerciseCreateDTO));
        log.info("Exercise created: " + exercise);
        exercisePreferenceService.updateAllExercisesList();
        return exercise;
    }

    @Transactional
    public boolean deleteExerciseSet(int id){
        
        if (exerciseRepository.existsById(id)) {
            exerciseRepository.deleteById(id);
            return true;
        }
        return false;
    }

    public List<Exercise> getAllExercises(){
        return exerciseRepository.findAll(Sort.by(Sort.Direction.DESC, "family"));
    };

    public Optional<Exercise> getById(int id){
        return exerciseRepository.findById(id);
    }

    public ExerciseListItemDTO getExerciseListItem(int id) {
        Exercise exercise = exerciseRepository.findById(id).orElseThrow(() -> new NotFoundException("Exercise not found"));
        double personalBest = 0;
        double oneRepMaxEst = 0;
        double seasonBest = 0;
        double seasonOneRepMax = 0;
        
        switch (exercise.getType()) {
            case ExerciseSetType.FREE_WEIGHT:
                int basePB = Objects.requireNonNullElse(exercise.getBasePB(), 1);
                personalBest = statsService.getPersonalBest(id, basePB);
                oneRepMaxEst = statsService.getBest1RMest(id);
                seasonBest = statsService.getSeasonBestWeight(id, basePB);
                seasonOneRepMax = statsService.getSeasonBest1RMest(id);
                break;
            case ExerciseSetType.ISOMETRIC:
                personalBest = statsService.getPersonalBestDuration(id);
                seasonBest = statsService.getSeasonBestDuration(id);
                break;
            case ExerciseSetType.BODYWEIGHT:
                personalBest = statsService.getPersonalBestReps(id);
                seasonBest = statsService.getSeasonBestReps(id);
                break;
        }
         
        return ExerciseListItemDTO.from(exercise, personalBest, oneRepMaxEst, seasonBest, seasonOneRepMax);
    }

    public List<ExerciseListItemDTO> getAllExerciseItems() {
        List<Exercise> exercises = exerciseRepository.findAll();
        return exercises.stream()
                        .map(exercise -> {
                            return getExerciseListItem(exercise.getId());
                        })
                        .collect(Collectors.toList());
    }

    public List<ExerciseListItemDTO> getExercisePreferenceListItems(String list) throws IOException {
        ExerciseListPreference defaultList = exercisePreferenceService.getListByName(list);
        if (defaultList == null) return List.of();

        // On prépare une Map des entités Exercise pour accès rapide par ID
        Map<Integer, Exercise> exerciseMap = exerciseRepository.findAll().stream()
                .collect(Collectors.toMap(Exercise::getId, Function.identity()));

        // Filtrer et trier les exercices visibles
        return defaultList.getExercises().stream()
                .filter(ExercisePreference::isVisible)  // Filtrer les exercices visibles
                .sorted(Comparator.comparingInt(ExercisePreference::getOrder))  // Trier par ordre
                .map(pref -> {
                    Exercise ex = exerciseMap.get(pref.getExerciseId());
                    return ex != null ? getExerciseListItem(ex.getId()) : null;
                })
                .filter(Objects::nonNull)  // Exclure les exercices nuls
                .collect(Collectors.toList());
    }

    public List<ExerciseListItemDTO> getAllExercisePreferenceListItems() throws IOException {
        return getExercisePreferenceListItems("all");
    }

    public ExerciseListItemDTO getExerciseListItemDTO(Exercise exercise, Double personalBest, Double oneRepMaxEst, Double seasonBest, Double seasonOneRepMax) {
        return  ExerciseListItemDTO.from(
                exercise,
                personalBest != null ? personalBest : 0.0,
                oneRepMaxEst != null ? oneRepMaxEst : 0.0,
                seasonBest != null ? seasonBest : 0.0,
                seasonOneRepMax != null ? seasonOneRepMax : 0.0);
    }

    public Exercise findById(int id) {
        return exerciseRepository.findById(id).orElseThrow(() -> new NotFoundException("Exercise not found"));
    }

    public Exercise updateExercise(ExerciseListItemDTO exerciseListItemDTO){
        return exerciseRepository.save(exerciseMapper.toEntity(exerciseListItemDTO));
    }

    public ExerciseUpdateDTO getExerciseUpdateDTO(int id) {
        return exerciseMapper.toExerciseUpdateDTO(exerciseRepository.getById(id));
    }

    public Map<String, String> getAllExerciseColors(){
        return exerciseRepository.findAll().stream()
                .collect(Collectors.toMap(
                        Exercise::getShortName,
                        exercise -> exercise.getColor() != null ? exercise.getColor() : "#666666"));
    }

    public List<String> getFamilyCodes() {
        return Arrays.stream(Family.values())
                .map(Family::getCode)
                .toList();
    }
}
