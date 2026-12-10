package com.example.footballanalysis.model.db;

/**
 * Why a verifier rejected a certificate. A fixed list, so no health data gets into a free text the parent reads.
 * WRONG_DATE: the result is right, the date is not; the parent submits it again with the date on the paper.
 */
public enum MedicalRejectionReason {
    ILLEGIBLE,
    NOT_REDACTED,
    WRONG_PERSON,
    RESULT_MISMATCH,
    WRONG_DATE,
    OTHER
}
