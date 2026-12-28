package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the user is in the app. 1.3: one home screen and a stack of detail screens (the four section bar of 1.2 is gone).
 * Back closes the top detail screen. On the home screen there is nothing to go up to, so Back leaves the app. Pure Java.
 */
final class NavState {
    static final int MAX_DEPTH = 5;

    /** What back() did. */
    static final int POPPED = 1, EXIT = 2;

    private final List<String> stack = new ArrayList<String>();

    /** The detail screen on top, or null on the home screen. */
    String top() {
        return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    int depth() {
        return stack.size();
    }

    boolean atRoot() {
        return stack.isEmpty();
    }

    /** Opens a detail screen. An empty id, one with a comma, a repeat of the top one or a too deep stack is refused. */
    boolean push(String id) {
        if (id == null || id.isEmpty() || id.indexOf(',') >= 0 || stack.size() >= MAX_DEPTH) return false;
        if (id.equals(top())) return false;
        stack.add(id);
        return true;
    }

    /** Closes the top detail screen. Returns the id it closed, or null on the home screen. */
    String pop() {
        return stack.isEmpty() ? null : stack.remove(stack.size() - 1);
    }

    /** POPPED when a detail screen closed, EXIT on the home screen. */
    int back() {
        return pop() != null ? POPPED : EXIT;
    }

    void toRoot() {
        stack.clear();
    }
}
