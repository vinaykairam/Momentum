package com.momentum.service;

import com.momentum.dto.Dtos.StreamSuggestionOption;
import com.momentum.dto.Dtos.StreamSuggestionResponse;
import com.momentum.model.Item;

import java.util.List;
import java.util.Map;

/** Exposes package-private helpers to tests in other packages. */
public final class TestAccess {

    private TestAccess() {
    }

    public static String lessonSection(String text, String heading) {
        return GeniusLab.lessonSection(text, heading);
    }

    public static String parseTitle(String title) {
        Item item = new Item();
        item.title = title;
        GeniusLab.Lesson lesson = GeniusLab.parse(item);
        return lesson == null ? null : lesson.subject() + " " + lesson.number();
    }

    public static String num(Object value) {
        return WorkoutService.num(value);
    }

    public static String formatLog(List<Map<String, Object>> log) {
        return WorkoutService.formatLog(log);
    }

    public static String renderTextBlock(String text) {
        return StaticHome.renderTextBlock(text);
    }

    public static StreamSuggestionResponse buildResponse(List<StreamSuggestionOption> options, String reasoning) {
        return StreamClassifier.buildResponse(options, reasoning);
    }
}
