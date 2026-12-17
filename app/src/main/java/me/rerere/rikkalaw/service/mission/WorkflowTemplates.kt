package me.rerere.rikkalaw.service.mission

/**
 * Built-in workflow documents for the workbench.
 *
 * A mission is only as good as its playbook. Shipping an empty `workflows/` folder forced every
 * user to invent the same six documents, so the app seeds a small library of real ones the first
 * time a mission workspace is created. They are ordinary Markdown files: the user can edit,
 * rename or delete them, and the launcher treats an edit as the new truth on the next round.
 *
 * Conventions shared by every template:
 * - The six sections match [MissionWorkflowDocs.template] so the editor and the model see the
 *   same shape.
 * - Steps are ordered and each one names an observable result, because a step that cannot be
 *   checked is a step the model will skip.
 * - The acceptance section is written as checkboxes so it can be copied into the mission's
 *   acceptance criteria.
 * - The last section always resolves conflict in favour of the mission goal.
 */
object WorkflowTemplates {

    data class Template(
        /** Stable id, also the default file stem. */
        val id: String,
        /** Short name shown in the workflow library. */
        val name: String,
        /** Grouping label in the library. */
        val category: String,
        /** One-line description for the list row. */
        val summary: String,
        /** Full Markdown body written to `workflows/<id>.md`. */
        val body: String,
    ) {
        /** File name the template is seeded under. */
        val fileName: String get() = "$id.md"
    }

    val ALL: List<Template> = listOf(
        Template(
            id = "coding",
            name = "Programming implementation",
            category = "Programming development",
            summary = "From requirements to runnable code: first read the code base, then implement it in small steps, and finally verify according to the user path.",
            body = """
                # Programming implementation

                ## Target
                Turn requirements into runnable and maintainable code and verify it on the real path.

                ## Input
                - Requirements and acceptance criteria (goal of this task)
                - Code base location, technology stack, build/test commands
                - Immutable modules, compatibility requirements, deadlines

                ## Steps
                1. Read the code: locate relevant modules, existing implementations, callers and tests; first recite the current behavior before taking action.
                2. Define a plan: List the minimum necessary changes and write down the impact; mark any uncertain assumptions first.
                3. Implement in small steps: only change one focus in each step, keep it consistent with the existing style of the project, and do not do irrelevant reconstruction.
                4. Self-test: Run the existing build, unit test, lint or minimal reproduction script of the project; if it fails, read the error first and then correct it.
                5. Regression: Check whether the changes affect adjacent functions, especially wrong branches and empty data.
                6. Delivery: Provide changed files, key diff instructions, verification commands and results.

                ## Output
                - Code changes (write the file path clearly)
                - Necessary tests or use cases
                - `docs/` or the change description in the task timeline: what was changed, why, and how to verify

                ## Acceptance
                - [ ] Each acceptance point in the requirements has a corresponding behavior
                - [ ] The build/test commands are actually run and the results are documented
                - [ ] No unspecified breaking changes or extraneous files
                - [ ] Known limitations and remaining risks are stated

                ## Notes
                - Don't rewrite modules without reading the code.
                - Don't declare tests that haven't been run as passed.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "bugfix",
            name = "Defect troubleshooting",
            category = "Programming development",
            summary = "Reproduce first and then repair: fix the minimum recurrence, locate the root cause, and prove that similar problems will no longer occur after repair.",
            body = """
                # Defect troubleshooting

                ## Target
                Find the root cause of the defect and fix it, while proving that the fix is ​​effective and does not introduce new regressions.

                ## Input
                - Phenomenon, error report, reproduction steps, frequency of occurrence
                - Related logs, versions, equipment/environment information
                - Desired behavior and business impact

                ## Steps
                1. Reproduction: Use the minimum steps to reproduce stably; if it cannot be reproduced, first add logs or narrow down the conditions.
                2. Positioning: Trace the calling chain outward from the error reporting point, distinguish between "trigger conditions" and "root causes", and do not stop at the first suspicious line.
                3. Hypothesis and verification: Only verify one hypothesis at a time and record evidence (logs, breakpoints, experiments).
                4. Repair: Perform minimal root cause repair; add defense when necessary, but do not cover up the problem with swallowing exceptions.
                5. Regression: Supplement a test or repeatable check that can cover the defect, and run the relevant test set.
                6. Review: describe the root cause, scope of impact, repair points and follow-up preventive measures.

                ## Output
                - Fix diff and description
                - Minimum steps to reproduce (fail before repair, pass after repair)
                - Regression testing or inspection scripts

                ## Acceptance
                - [ ] Original reproduction steps passed after fix
                - [ ] The root cause is supported by evidence, not just "it will be fine if it is changed"
                - [ ] The relevant tests passed and the parts that were not run have been explained.
                - [ ] Impact scope and rollback method have been recorded

                ## Notes
                - Don't make blind changes without reproducing.
                - Don't spread a bug fix into a large-scale refactoring.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "visual",
            name = "visual creation",
            category = "artistic creation",
            summary = "From style board to complete set of pictures: first determine the visual language, then generate, screen, unify and deliver.",
            body = """
                #visualcreation

                ## Target
                Produce a set of visual works (illustrations, posters, characters, interface concepts, etc.) with a unified style that can be used directly.

                ## Input
                - Purpose, dimensions/proportions, delivery format
                - Theme, mood, audience, elements that must appear
                - Reference images or style keywords; prohibited elements

                ## Steps
                1. Set direction: Use 3-5 keywords to describe the visual language (composition, light, material, color, texture).
                2. Make a prototype: first make a low-resolution sketch or 2-3 directions, compare it and then go into refinement.
                3. Finalize: Determine the composition and color matching, and record reusable prompt words/parameters/material sources.
                4. Complete set: Expand the required sizes and variations according to the same visual language, keeping the characters, light sources, and color palette consistent.
                5. Inspect: Zoom in to see common flaws such as hands, text, edges, repeated textures, etc.; redraw parts if necessary.
                6. Delivery: Export to target format, with source files, prompt words and authorization/material description attached.

                ## Output
                - Finished drawing (according to agreed size and format)
                - Source files/project files
                - Prompt words, parameters, reference material list

                ## Acceptance
                - [ ] The theme and required elements are complete, and the prohibited elements do not appear.
                - [ ] The complete set of works has the same style
                - [ ] There are no blurs, typos, or obvious structural errors at the target size.
                - [ ] The delivery format and naming conform to the convention

                ## Notes
                - Do not directly use copyrighted material from unknown sources.
                - Don’t treat low-resolution sketches as final deliverables.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "writing",
            name = "literary creation",
            category = "literary creation",
            summary = "From setting to final draft: first establish the characters and conflicts, then write the scenes, and finally unify the tone and rhythm.",
            body = """
                #literary creation

                ## Target
                Complete a literary work (short story, chapter, screenplay, etc.) with a unified tone, believable characters, and clear progression.

                ## Input
                - Genre, length, target readers, publishing scenario
                - Theme and emotional tone; required/prohibited content
                - Existing settings, character biographies, and previous articles (if any)

                ## Steps
                1. Establish the skeleton: a one-sentence story (who wants what, what is in the way, and at what cost).
                2. Define the characters: the desires, fears, and speaking styles of the main characters; the supporting characters only retain the function of promoting the plot.
                3. Arrange scenes: Write down "Enter State → Conflict → Change → Exit State" for each scene, and delete scenes that do not change anything.
                4. Write the first draft: Write one scene at a time without refining the beginning over and over during the first draft stage.
                5. Revision: Check whether the perspective is consistent, whether the timeline is consistent, whether the dialogue matches the characters, and whether the ending fulfills the beginning.
                6. Read aloud: Read it through, delete repeated explanations and stacked adjectives, and confirm the rhythm.

                ## Output
                - Final draft (Markdown or agreed format)
                - Character/setting biography
                - Revision description: what was changed and why

                ## Acceptance
                - Questions established at the beginning of [ ] are answered at the end
                - [ ] The main characters have identifiable desires and changes
                - [ ] Consistency in perspective, tense, and person
                - [ ] The length and format comply with the agreement

                ## Notes
                - Don’t use summary instead of scene, don’t use explanation instead of action.
                - Does not imitate the distinctive style of a living author to a recognizable degree.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "research",
            name = "Research and analysis",
            category = "Research and analysis",
            summary = "Ask the right questions first, then find primary sources, cross-verify and come up with actionable conclusions.",
            body = """
                #Research and analysis

                ## Target
                Answer a clear decision question, support your conclusion with reliable sources, and provide actionable recommendations.

                ## Input
                - Decision-making problems and usage scenarios
                - Time range, region, target range
                - Sources that already have data and must be excluded

                ## Steps
                1. Split the problem: Divide the big problem into 3-6 verifiable sub-problems, and write down what evidence is needed for each sub-problem.
                2. Find sources: Prioritize primary sources (official documents, original data, statements from parties), and record the release date.
                3. Cross-validation: Key figures must be obtained from at least two independent sources; in case of conflict, the differences and reasons for acceptance shall be explained.
                4. Build a structure: organize evidence by sub-questions and distinguish facts, inferences, and hypotheses.
                5. Draw conclusions: Give recommended solutions, applicable conditions, main risks and unsuggested practices.
                6. Leave traces: Save links, access dates, and key excerpts for easy review.

                ## Output
                - Research report (conclusion first, with evidence)
                - List of sources (link + date + statement of credibility)
                - Actionable recommendations and next steps

                ## Acceptance
                - [ ] Every conclusion can be traced back to the source or calculation process
                - [ ] Key figures are cross-validated
                - [ ] Facts, inferences, and assumptions are labeled separately
                - [ ] Report answers the original decision question

                ## Notes
                - Do not treat the search summary as the original text and do not quote links that cannot be opened.
                - Do not withhold evidence that conflicts with the conclusion.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "media",
            name = "Video and audio",
            category = "content production",
            summary = "From script to finished film: first determine the pacing and storyboarding, then dubbing/scoring, rendering, checking, and delivery.",
            body = """
                #Video & Audio Production

                ## Target
                Produce a video or audio work with complete rhythm, synchronized audio and video, and can be directly released.

                ## Input
                - Platform, duration, frame, delivery format
                - Topic, audience, information that must appear
                - Materials, dubbing/soundtrack, and subtitle requirements

                ## Steps
                1. Write a script: Press "Hook → Expand → Turn → End" to write scenes or paragraphs, and mark the duration of each paragraph.
                2. Prepare materials: Create separate directories for images, dubbing, music, and sound effects, and record sources and authorizations.
                3. Rough cut: First assemble the structure according to the script, confirm that the information is complete, and then process the rhythm.
                4. Refinement: Unify volume, subtitles, transitions, and colors; check audio-visual synchronization and black frames.
                5. Export: Export according to platform requirements, check resolution, bit rate, loudness, first and last frames.
                6. Delivery: attached with script, material list, project documents and finished film.

                ## Output
                - Finished film (agreed format and resolution)
                - Script/Storyboard
                - Materials and authorization list

                ## Acceptance
                - [ ] Duration, frame, and format meet platform requirements
                - [ ] Audio and video synchronization, no popping sounds, black frames, or typos
                - [ ] The subtitles are consistent with the spoken broadcast
                - [ ] Source of material can be traced

                ## Notes
                - Do not use unauthorized music, fonts and image materials.
                - Don't publish directly without checking loudness.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
        Template(
            id = "automation",
            name = "Operations and Automation",
            category = "Operational automation",
            summary = "Turn repetitive processes into automatic tasks that can be scheduled, checked, and recoverable if failed.",
            body = """
                # Operations and Automation

                ## Target
                Turn a repetitive process into an automated task that is stable, observable, and recoverable from failures.

                ## Input
                - Trigger conditions (time, event, manual)
                - Input data and output targets
                - How to handle failure and notification objects

                ## Steps
                1. Draw the process: Write the current situation into steps, and mark manual judgment points, external dependencies and failure points.
                2. Set boundaries: clarify what automatic tasks do and do not do; steps that require human confirmation are marked separately.
                3. Manually run through it first: manually execute it with real data and record the time consumption and output of each step.
                4. Automation: scripting/tooling, adding input validation, idempotence, timeout and retry limit.
                5. Add observation: record the status, time taken, and product location of each run; if it fails, you must be able to see which step it is stuck at.
                6. Trial run: Run 2-3 times continuously to cover empty data, repeated triggers and external failures.
                7. Delivery: operation instructions, rollback method, maintenance entrance.

                ## Output
                - Automation script/task configuration
                - Operation log and product directory
                - Operation manual (how to pause, rerun, rollback)

                ## Acceptance
                - [ ] The results of multiple consecutive runs are consistent (idempotent)
                - [ ] External failure has clear error reporting and recovery path
                - [ ] Logs are available for key steps.
                - [ ] Manual confirmation points are not silently skipped

                ## Notes
                - Do not batch modify production data without backup.
                - No unlimited retries or infinite loops.
                - When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.
            """.trimIndent(),
        ),
    )

    /** Lookup by id or Chinese/English name, case-insensitive. Null when unknown. */
    fun find(key: String): Template? {
        val normalized = key.trim().removeSuffix(".md")
        if (normalized.isBlank()) return null
        return ALL.firstOrNull { template ->
            template.id.equals(normalized, ignoreCase = true) ||
                template.name.equals(normalized, ignoreCase = true)
        }
    }

    /** `id.md` for every template, in declaration order. */
    fun fileNames(): List<String> = ALL.map { it.fileName }
}
