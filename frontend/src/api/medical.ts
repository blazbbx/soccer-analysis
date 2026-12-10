import axios from "axios";
import { customInstance } from "./axiosInstance";

export type MedicalState =
  | "MISSING"
  | "RESULT_MISSING"
  | "UNVERIFIED"
  | "EXPIRED"
  | "EXPIRING"
  | "VALID"
  | "SUSPENDED"
  | "NOT_FIT";
export type MedicalResult = "VERSENYEZHET" | "ALKALMAS" | "NEM_ALKALMAS" | "IDEIGLENESEN_ELTILTVA" | "VEGLEGESEN_ELTILTVA";
export type MedicalRejectionReason = "ILLEGIBLE" | "NOT_REDACTED" | "WRONG_PERSON" | "RESULT_MISMATCH" | "WRONG_DATE" | "OTHER";
export type MedicalMode = "INHERIT" | "ON" | "OFF";
export type MedicalEvidence = "INHERIT" | "DATE_ONLY" | "REDACTED_FILE";
export type MedicalSubmitterRole = "PARENT" | "CLUB_ADMIN" | "ADMIN" | "PLAYER" | "COACH";
export type MedicalVerificationMethod = "ORIGINAL" | "FILE";

export const MEDICAL_RESULTS: readonly MedicalResult[] = [
  "VERSENYEZHET",
  "ALKALMAS",
  "IDEIGLENESEN_ELTILTVA",
  "NEM_ALKALMAS",
  "VEGLEGESEN_ELTILTVA",
] as const;

/** NEM_ALKALMAS and VEGLEGESEN_ELTILTVA come without a date. */
export const resultHasDate = (result?: MedicalResult | "") => Boolean(result) && result !== "NEM_ALKALMAS" && result !== "VEGLEGESEN_ELTILTVA";

/** What the server stores: the redaction editor takes a PDF, JPEG or PNG and turns it into one JPEG. */
export const MEDICAL_CONTENT_TYPES = ["image/jpeg"] as const;
export const MEDICAL_MAX_BYTES = 10 * 1024 * 1024;
export const MEDICAL_NOTICE_MAX_BYTES = 5 * 1024 * 1024;

export interface MedicalHistoryItem {
  result?: MedicalResult;
  validUntil?: string;
  submittedAt?: string;
  submittedByFirstName?: string;
  submittedByLastName?: string;
  submittedByRole?: MedicalSubmitterRole;
  supersededAt?: string;
  withdrawnAt?: string;
  rejectedAt?: string;
  verifiedAt?: string;
}

export interface MedicalNoticeItem {
  clubId: string;
  clubName?: string;
  legalBasis?: string;
  noticeKind?: "URL" | "FILE";
}

/**
 * Fields the caller may not see are left out. `resultAllowsTraining` and `resultAllowsCompeting` are what the paper
 * says, not a permission: they are shown only together with the status sentence.
 */
export interface MedicalStatus {
  required: boolean;
  status?: MedicalState;
  result?: MedicalResult;
  resultAllowsTraining?: boolean;
  resultAllowsCompeting?: boolean;
  validUntil?: string;
  daysRemaining?: number;
  certificateId?: string;
  hasFile?: boolean;
  submittedAt?: string;
  submittedByFirstName?: string;
  submittedByLastName?: string;
  submittedByRole?: MedicalSubmitterRole;
  history?: MedicalHistoryItem[];
  canUploadMedical?: boolean;
  /** Only on the player's own `/me/medical`: the profile the upload and file endpoints take. */
  profileId?: string;
  notices?: MedicalNoticeItem[];
  fileRequired?: boolean;
  fileRequestedNext?: boolean;
  verified?: boolean;
  verifiedAt?: string;
  verifiedByFirstName?: string;
  verifiedByLastName?: string;
  verifiedByRole?: MedicalSubmitterRole;
  verificationMethod?: MedicalVerificationMethod;
  coachFileAccess?: boolean;
  adult?: boolean;
  parentAccessAllowed?: boolean;
  /** Only while there is no newer row: why a verifier rejected the last one. */
  rejectionReason?: MedicalRejectionReason;
  rejectedAt?: string;
  rejectedByRole?: MedicalSubmitterRole;
  /**
   * Only to the parent and the child's own account: the clubs that see the certificate now (requiring and ready), each
   * with its law and notice, so the family learns about a club that started to see it later.
   */
  seenBy?: MedicalNoticeItem[];
  /** Only to the parent and the child's own account: requiring, ready clubs whose notice the family has not accepted yet. */
  clubsAwaitingAcceptance?: MedicalNoticeItem[];
  /** Only to a club admin or a coach: the family has not accepted its club yet, so it sees no certificate. */
  acceptancePending?: boolean;
  /**
   * Only to a club admin or a coach: its own entry goes through now. False while the family has not accepted its club
   * and the child already has a certificate (the server would answer 409 club_not_accepted).
   */
  entryAllowed?: boolean;
  /** A new certificate can be submitted now: a requiring club is ready. */
  submissionOpen?: boolean;
  /** Only to a coach who sees an unverified certificate: how its verification goes (from the file only if there is one). */
  verifyMethod?: MedicalVerificationMethod;
}

export interface TeamMedicalStatusItem {
  profileId: string;
  status: MedicalState;
  result?: MedicalResult;
  resultAllowsTraining?: boolean;
  resultAllowsCompeting?: boolean;
  validUntil?: string;
  daysRemaining?: number;
  verified?: boolean;
}

export interface TeamMedicalStatus {
  enabled: boolean;
  mode: MedicalMode;
  evidence: MedicalEvidence;
  items: TeamMedicalStatusItem[];
}

export type ClubMedicalMissing = "agreement" | "legalBasis" | "notice";

/** A club's signed data processing agreement, recorded by the platform admin. */
export interface ClubMedicalAgreement {
  id: string;
  dpaVersion: string;
  recordedAt: string;
  active: boolean;
  endedAt?: string;
  endKind?: "WITHDRAWN" | "REPLACED";
  withdrawalReason?: string;
}

export interface ClubMedicalSettings {
  clubId: string;
  mode: "ON" | "OFF";
  acknowledgedAt?: string;
  historyRetentionYears: number;
  evidence: "DATE_ONLY" | "REDACTED_FILE";
  legalBasis?: string;
  notice?: { kind: "URL" | "FILE"; updatedAt?: string; version: number };
  currentDpaVersion?: string;
  dpaDocumentUrl?: string;
  noticeTemplateUrl?: string;
  ready: boolean;
  missing: ClubMedicalMissing[];
  storageSecure: boolean;
  storageIssues: string[];
  coachFileAccess: boolean;
  coachFileAccessAcknowledgedAt?: string;
  /** Version of the club's live signed agreement; collection is available while it equals currentDpaVersion. */
  agreementVersion?: string;
}

export interface ClubMedicalSettingsUpdate {
  mode?: "ON" | "OFF";
  acknowledged?: boolean;
  confirmDeletion?: boolean;
  historyRetentionYears?: number;
  legalBasis?: string;
  noticeUrl?: string;
  evidence?: "DATE_ONLY" | "REDACTED_FILE";
  coachFileAccess?: boolean;
  coachFileAccessAcknowledged?: boolean;
}

export type ClubMedicalFilter = "UNVERIFIED" | "EXPIRING" | "NOT_COMPETING" | "BANNED" | "RESULT_MISSING" | "MISSING";
export const CLUB_MEDICAL_FILTERS: readonly ClubMedicalFilter[] = [
  "UNVERIFIED",
  "EXPIRING",
  "NOT_COMPETING",
  "BANNED",
  "RESULT_MISSING",
  "MISSING",
] as const;

export interface ClubMedicalStatusItem {
  profileId: string;
  firstName?: string;
  lastName?: string;
  teamIds: string[];
  status: MedicalState;
  result?: MedicalResult;
  resultAllowsTraining?: boolean;
  resultAllowsCompeting?: boolean;
  validUntil?: string;
  daysRemaining?: number;
  verified: boolean;
  certificateId?: string;
  hasFile?: boolean;
  fileRequired: boolean;
  /**
   * The club's own entry goes through now. False while the club cannot collect, or while the family has not accepted
   * the club and the child already has a certificate (the server would answer 409 club_not_accepted).
   */
  entryAllowed: boolean;
}

export interface MedicalTeamRef {
  teamId: string;
  name?: string;
}

export interface ClubMedicalStatus {
  /** The club may collect now; while it may not, it sees no certificate and cannot enter or verify one. */
  ready: boolean;
  teamsWithoutCoach: MedicalTeamRef[];
  teams: MedicalTeamRef[];
  counts: Record<ClubMedicalFilter, number>;
  page: { items: ClubMedicalStatusItem[]; page: number; size: number; total: number; totalPages: number };
}

interface MedicalUpload {
  certificateId: string;
  uploadUrl?: string;
  expiresInSeconds?: number;
  completed: boolean;
}

const json = (body: unknown) => ({
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify(body),
});

let activeView: string | undefined;

/**
 * The sidebar's hat, kept in step by the ViewProvider. A child's sport medical calls send it, so a user who is a coach
 * in one club and a club admin in another is answered in the hat it chose, not the one the server would pick.
 */
export const setMedicalView = (view: string | null) => {
  activeView = view ? view.toUpperCase() : undefined;
};

const inView = () => (activeView ? { params: { view: activeView } } : {});

/** With the hat: one child reads differently as coach and as club admin. */
export const medicalQueryKey = (profileId: string) => ["medical", profileId, activeView ?? ""] as const;
export const myMedicalQueryKey = ["medical", "me"] as const;
export const teamMedicalQueryKey = (teamId: string) => ["medical", "team", teamId] as const;
export const clubMedicalQueryKey = (clubId: string) => ["medical", "club", clubId] as const;
export const clubMedicalTeamsQueryKey = (clubId: string) => ["medical", "club", clubId, "teams"] as const;
export const clubMedicalStatusQueryKey = (clubId: string, filter: ClubMedicalFilter | null, teamId: string | null, page: number) =>
  ["medical", "club", clubId, "status", filter, teamId, page] as const;
export const clubMedicalAgreementsQueryKey = (clubId: string) => ["medical", "club", clubId, "agreements"] as const;

export const getMedicalStatus = (profileId: string) =>
  customInstance<MedicalStatus>(`/api/player-profiles/${profileId}/medical`, { method: "GET", ...inView() });

export const getMyMedicalStatus = () =>
  customInstance<MedicalStatus>("/api/me/medical", { method: "GET" });

export const getTeamMedicalStatus = (teamId: string) =>
  customInstance<TeamMedicalStatus>(`/api/teams/${teamId}/medical-status`, { method: "GET" });

export const setTeamMedicalMode = (
  teamId: string,
  body: { mode?: MedicalMode; evidence?: MedicalEvidence; confirmDeletion?: boolean; acknowledged?: boolean },
) =>
  customInstance<TeamMedicalStatus>(`/api/teams/${teamId}/medical-mode`, { method: "PUT", ...json(body) });

export const getClubMedicalSettings = (clubId: string) =>
  customInstance<ClubMedicalSettings>(`/api/clubs/${clubId}/medical-settings`, { method: "GET" });

export const updateClubMedicalSettings = (clubId: string, body: ClubMedicalSettingsUpdate) =>
  customInstance<ClubMedicalSettings>(`/api/clubs/${clubId}/medical-settings`, { method: "PUT", ...json(body) });

/** The club's privacy notice as a PDF; it goes through the server (not health data). */
export const uploadClubMedicalNotice = (clubId: string, file: File) => {
  const form = new FormData();
  form.append("file", file);
  return customInstance<ClubMedicalSettings>(`/api/clubs/${clubId}/medical-notice`, { method: "PUT", body: form });
};

export const removeClubMedicalNotice = (clubId: string) =>
  customInstance<void>(`/api/clubs/${clubId}/medical-notice`, { method: "DELETE" });

export const getClubMedicalNotice = (clubId: string) =>
  customInstance<{ kind: "URL" | "FILE"; url: string; expiresInSeconds?: number }>(`/api/clubs/${clubId}/medical-notice`, {
    method: "GET",
  });

export const MEDICAL_AGREEMENT_MAX_BYTES = 5 * 1024 * 1024;

export const getClubMedicalAgreements = (clubId: string) =>
  customInstance<ClubMedicalAgreement[]>(`/api/clubs/${clubId}/medical-agreements`, { method: "GET" });

/** Platform admin only: uploading the signed PDF makes collection available to the club. */
export const recordClubMedicalAgreement = (clubId: string, file: File) => {
  const form = new FormData();
  form.append("file", file);
  return customInstance<ClubMedicalAgreement>(`/api/clubs/${clubId}/medical-agreements`, { method: "POST", body: form });
};

export const withdrawClubMedicalAgreement = (clubId: string, reason: string) =>
  customInstance<void>(`/api/clubs/${clubId}/medical-agreements/withdrawal`, { method: "POST", ...json({ reason }) });

export const openClubMedicalAgreement = (clubId: string, agreementId: string) =>
  customInstance<{ url: string; expiresInSeconds: number }>(
    `/api/clubs/${clubId}/medical-agreements/${agreementId}/file`,
    { method: "GET" },
  );

export const getClubMedicalStatus = (clubId: string, filter: ClubMedicalFilter | null, teamId: string | null, page: number, size: number) => {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  if (filter) params.set("filter", filter);
  if (teamId) params.set("teamId", teamId);
  return customInstance<ClubMedicalStatus>(`/api/clubs/${clubId}/medical-status?${params.toString()}`, { method: "GET" });
};

export const setMedicalUploadRight = (profileId: string, allowed: boolean) =>
  customInstance<{ allowed: boolean }>(`/api/player-profiles/${profileId}/medical-upload-right`, {
    method: "PUT",
    ...json({ allowed }),
    ...inView(),
  });

export const setMedicalParentAccess = (allowed: boolean) =>
  customInstance<{ allowed: boolean }>("/api/me/medical/parent-access", { method: "PUT", ...json({ allowed }) });

export const verifyMedical = (
  profileId: string,
  body: { result: MedicalResult; validUntil?: string; method: MedicalVerificationMethod },
) =>
  customInstance<MedicalStatus>(`/api/player-profiles/${profileId}/medical/verification`, { method: "POST", ...json(body), ...inView() });

export const rejectMedical = (
  profileId: string,
  body: { result?: MedicalResult; validUntil?: string; method: MedicalVerificationMethod; reason: MedicalRejectionReason },
) =>
  customInstance<MedicalStatus>(`/api/player-profiles/${profileId}/medical/rejection`, { method: "POST", ...json(body), ...inView() });

export const submitMedicalInPerson = (profileId: string, body: { result: MedicalResult; validUntil?: string }) =>
  customInstance<MedicalStatus>(`/api/player-profiles/${profileId}/medical/in-person`, {
    method: "POST",
    ...json({ ...body, seenOriginal: true }),
    ...inView(),
  });

export const openMedicalFile = (profileId: string, certificateId: string) =>
  customInstance<{ url: string; expiresInSeconds: number }>(
    `/api/player-profiles/${profileId}/medical-certificates/${certificateId}/file`,
    { method: "GET", ...inView() },
  );

/** The family accepts one more club's notice; from then on that club sees the child's certificate. */
export const acceptMedicalClub = (profileId: string, clubId: string) =>
  customInstance<MedicalStatus>(`/api/player-profiles/${profileId}/medical/club-acceptances`, {
    method: "POST",
    ...json({ clubId, acknowledged: true }),
  });

export const withdrawMedicalCertificate = (profileId: string, certificateId: string) =>
  customInstance<void>(`/api/player-profiles/${profileId}/medical-certificates/${certificateId}`, { method: "DELETE", ...inView() });

/** Pauses before each new try of the last step while the file storage answers 503. */
const COMPLETE_RETRY_DELAYS_MS = [1000, 3000];

export interface MedicalSubmission {
  result: MedicalResult;
  validUntil?: string;
  /** Only where the club asks for the redacted copy. */
  file?: File;
}

/**
 * A submission. Date-only: one call, the row is current at once. With a file, three steps: the server opens a
 * pending row and a 10-minute signed URL, the browser puts the file there (the signature binds the size), and the
 * server checks the stored object. A rejected upload starts again from step one; a 503 from the last step means the
 * storage was unreachable and the pending row is kept, so only that step is tried again.
 */
export const submitMedicalCertificate = async (profileId: string, submission: MedicalSubmission) => {
  const { result, validUntil, file } = submission;
  const started = await customInstance<MedicalUpload>(`/api/player-profiles/${profileId}/medical-certificates`, {
    method: "POST",
    ...json(file
      ? { result, validUntil, acknowledged: true, contentType: file.type, sizeBytes: file.size, redactionConfirmed: true }
      : { result, validUntil, acknowledged: true }),
    ...inView(),
  });
  if (started.completed || !file || !started.uploadUrl) return undefined;
  await axios.put(started.uploadUrl, file, { headers: { "Content-Type": file.type } });
  const complete = () =>
    customInstance<MedicalStatus>(
      `/api/player-profiles/${profileId}/medical-certificates/${started.certificateId}/complete`,
      { method: "POST", ...inView() },
    );
  for (const delay of COMPLETE_RETRY_DELAYS_MS) {
    try {
      return await complete();
    } catch (err) {
      if (!axios.isAxiosError(err) || err.response?.status !== 503) throw err;
      await new Promise((resolve) => setTimeout(resolve, delay));
    }
  }
  return complete();
};
