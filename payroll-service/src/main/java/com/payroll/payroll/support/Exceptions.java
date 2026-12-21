package com.payroll.payroll.support;

public final class Exceptions {
    private Exceptions() {}

    public static class NotFound extends RuntimeException {
        public NotFound(String message) { super(message); }
    }

    public static class Conflict extends RuntimeException {
        public Conflict(String message) { super(message); }
    }

    public static class FeatureDisabled extends RuntimeException {
        public FeatureDisabled(String feature) { super("feature disabled: " + feature); }
    }
}
