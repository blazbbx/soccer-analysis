package com.example.footballanalysis.model.requests;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The whole answer at once: nothing is stored before the hand-in. No version comes along: a published homework's
 * questions never change, so the page cannot show old ones.
 */
public record SubmitAssignmentRequest(
        @Size(max = 10000) String responseText,
        @Size(max = 30) List<@Valid HomeworkAnswerRequest> answers
) {}
