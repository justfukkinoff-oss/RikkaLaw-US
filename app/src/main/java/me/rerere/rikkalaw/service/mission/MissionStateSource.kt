package me.rerere.rikkalaw.service.mission

/**
 * Batch F - Read exit from task status file (`task-state.md`).
 *
 * When running, ask it to do two things: inject the content into the prompt word ([MissionLauncher]) before each round starts, and compare the fingerprints after each round to see if there are any
 * Updated ([MissionSupervisor]). DI is connected to `WorkspaceRepository.readText` to test the fake implementation.
 *
 * The implementation must be tolerant: the file does not exist / the workspace is gone / null is returned if the read fails, and a round of tasks must not be blocked because of "unable to read progress".
 */
fun interface MissionStateSource {

    /** Read `task-state.md` in the FILES root directory of the workspace; it does not exist or cannot be read and returns null. */
    suspend fun read(workspaceId: String): String?
}
