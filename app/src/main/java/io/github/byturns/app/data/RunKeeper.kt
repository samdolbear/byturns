package io.github.byturns.app.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

/** Keeps what became of each step of a procedure in line with what became of the whole. */
class RunKeeper(db: ByturnsDatabase) {
    private val lists = db.checklists()
    private val runs = db.runs()

    /**
     * The whole was marked in one go, such as by its box on Today. Steps without an answer get the same outcome, and so
     * do those that had the old one. A step that was answered differently by itself keeps its own.
     *
     * @param byHand false when its time was up.
     */
    suspend fun follow(whole: Occurrence, before: Outcome, now: ZonedDateTime, byHand: Boolean = true) {
        val procedure = whole.procedureId ?: return
        val state = RowState(now.toInstant())
        val run = runs.run(whole.id) ?: Run(whole.id, procedure, whole.id, whole.dueDate, state = state)
        val there = runs.steps(run.id).associateBy { it.itemId }
        val steps = if (before == Outcome.OPEN || there.isEmpty()) lists.itemIds(procedure) else there.keys
        val finished = if (whole.outcome == Outcome.OPEN || !byHand) null else run.finishedAt ?: now.toLocalDateTime()
        runs.save(listOf(run.copy(procedureId = procedure, outcome = whole.outcome, finishedAt = finished, state = state)))
        runs.saveSteps(
            steps.filter { id -> there[id]?.outcome.let { it == null || it == Outcome.OPEN || it == before } }
                .map { RunStep(RunStep.idFor(run.id, it), run.id, it, whole.outcome, whole.doneAt, state) },
        )
    }

    /** Closes the runs opened from Lists on an earlier day. One with nothing ticked was only looked at, so it goes. */
    suspend fun closeOld(today: LocalDate, now: ZonedDateTime) {
        val state = RowState(now.toInstant())
        for (run in runs.unfinished().filter { it.occurrenceId == null && it.day < today }) {
            val answered = runs.steps(run.id).filter { it.outcome != Outcome.OPEN }.map { it.itemId }.toSet()
            runs.save(listOf(if (answered.isEmpty()) run.copy(state = state.copy(deletedAt = state.changedAt)) else run.copy(outcome = Outcome.NOT_DONE, state = state)))
            if (answered.isNotEmpty()) runs.saveSteps((lists.itemIds(run.procedureId) - answered).map { RunStep(RunStep.idFor(run.id, it), run.id, it, Outcome.NOT_DONE, state = state) })
        }
    }

    /**
     * Saves what became of some steps. Once every step has an answer, the run is finished.
     *
     * @param timeIsUp the run can't be open any more.
     * @return what became of the whole.
     */
    suspend fun mark(shown: Run, outcomes: Map<String, Outcome>, timeIsUp: Boolean, now: ZonedDateTime): Run {
        val state = RowState(now.toInstant())
        val at = now.toLocalDateTime()
        val run = runs.run(shown.id) ?: shown
        val there = runs.steps(run.id).associate { it.itemId to it.outcome }
        val all = there + outcomes
        // A step added to the procedure since doesn't open a finished run again.
        val steps = if (run.outcome == Outcome.OPEN || there.isEmpty()) lists.itemIds(run.procedureId) else all.keys.toList()
        val outcome = when {
            // Its time was up with steps left. Correcting one doesn't say the whole was done.
            timeIsUp && run.outcome != Outcome.OPEN && run.finishedAt == null -> run.outcome
            else -> together(steps.map { all[it] ?: Outcome.OPEN })
        }
        val saved = run.copy(outcome = outcome, finishedAt = if (outcome == Outcome.OPEN) null else run.finishedAt ?: at.takeUnless { timeIsUp }, state = state)
        runs.save(listOf(saved))
        runs.saveSteps(outcomes.map { (id, its) -> RunStep(RunStep.idFor(run.id, id), run.id, id, its, at.takeIf { its == Outcome.DONE && !timeIsUp }, state) })
        return saved
    }

    companion object {
        /** Done if any step was; otherwise not done if any step wasn't; otherwise skipped. */
        fun together(steps: List<Outcome>): Outcome = when {
            steps.isEmpty() || Outcome.OPEN in steps -> Outcome.OPEN
            Outcome.DONE in steps -> Outcome.DONE
            Outcome.NOT_DONE in steps -> Outcome.NOT_DONE
            else -> Outcome.SKIPPED
        }

        /** The run to show for one occurrence, whether it has been started or not. */
        fun runOf(occurrence: Occurrence, runs: List<Run>): Run? = occurrence.procedureId?.let { procedure ->
            runs.find { it.id == occurrence.id } ?: Run(occurrence.id, procedure, occurrence.id, occurrence.dueDate, occurrence.outcome, state = occurrence.state)
        }

        /**
         * The run to show for a procedure opened from Lists: the one that is due, then one that was started, then the last
         * one finished today. Otherwise a new one, which is only saved once something in it is ticked.
         */
        fun runNow(procedureId: String, occurrences: List<Occurrence>, runs: List<Run>, today: LocalDate): Run {
            val due = occurrences.filter { it.outcome == Outcome.OPEN && it.dueDate <= today }.minByOrNull { it.dueDate }
            return due?.let { runOf(it, runs) }
                ?: runs.find { it.occurrenceId == null && it.outcome == Outcome.OPEN && it.day == today }
                ?: runs.filter { it.finishedAt?.let { at -> it.day == today || at.toLocalDate() == today } == true }.maxByOrNull { it.finishedAt ?: LocalDateTime.MIN }
                ?: newRun(procedureId, runs, today)
        }

        /** Its ID is worked out, so two quick taps make one run, not two. */
        fun newRun(procedureId: String, runs: List<Run>, today: LocalDate) =
            Run(RunStep.idFor(procedureId, "$today/${runs.count { it.occurrenceId == null && it.day == today }}"), procedureId, day = today, state = RowState(java.time.Instant.EPOCH))
    }
}
