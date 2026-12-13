// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 ModLint contributors
package com.modlint.agent.testkit;

import java.util.Objects;

/** The few assertions the tests need, so the build stays JDK-only. */
public final class Assert {
    private Assert() {}

    public static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void eq(String message, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void isTrue(String message, boolean condition) {
        if (!condition) throw new AssertionError(message);
    }

    public static void isNull(Object value) {
        if (value != null) throw new AssertionError("expected null but was <" + value + ">");
    }

    public static void notNull(Object value) {
        if (value == null) throw new AssertionError("expected a value but was null");
    }

    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    public static <T extends Throwable> T fails(Class<T> type, ThrowingRunnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) return type.cast(t);
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + t, t);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " but nothing was thrown");
    }
}
