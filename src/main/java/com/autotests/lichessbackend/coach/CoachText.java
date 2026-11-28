package com.autotests.lichessbackend.coach;

public record CoachText(String title, String explanation, String practiceTip) {
    public CoachText {
        validate(title, 160); validate(explanation, 3500); validate(practiceTip, 800);
        if (explanation.codePoints().filter(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.CYRILLIC).count() < 10) {
            throw new IllegalArgumentException("Coach explanation must be in Russian");
        }
    }
    private static void validate(String value, int limit) {
        if (value == null || value.isBlank() || value.length() > limit || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid coach explanation field");
        }
    }
}
