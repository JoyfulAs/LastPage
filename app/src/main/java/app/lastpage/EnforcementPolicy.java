package app.lastpage;

/** Pure enforcement decisions so the redirect/fallback sequence can be unit tested. */
final class EnforcementPolicy {
    enum Action { OPEN_MESSAGES, WAIT, HOME }

    private EnforcementPolicy() { }

    static Action next(Rules.App app, boolean redirectAttempted, long redirectDeadline, long now) {
        if (app == Rules.App.YOUTUBE) return Action.HOME;
        if (!redirectAttempted) return Action.OPEN_MESSAGES;
        return now < redirectDeadline ? Action.WAIT : Action.HOME;
    }
}
