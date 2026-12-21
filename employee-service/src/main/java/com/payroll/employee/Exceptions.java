package com.payroll.employee;

final class Exceptions {
    private Exceptions() {}

    static class NotFound extends RuntimeException {
        NotFound(String m) { super(m); }
    }

    static class Conflict extends RuntimeException {
        Conflict(String m) { super(m); }
    }
}
