package com.autotests.lichessbackend.coach;

public class CoachUnavailableException extends RuntimeException {
    public CoachUnavailableException(String message) { super(message); }
    public CoachUnavailableException(String message, Throwable cause) { super(message, cause); }
}
