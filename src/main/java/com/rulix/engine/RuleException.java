package com.rulix.engine;

/** A mistake in a rule. It stops the run and is shown on the node, and never gets into the game. */
public class RuleException extends RuntimeException {
    public RuleException(String message) { super(message, null, false, false); }

    /** The rule did too much and has to be stopped until someone changes it. */
    static final class Runaway extends RuleException {
        Runaway(String message) { super(message); }
    }
}
