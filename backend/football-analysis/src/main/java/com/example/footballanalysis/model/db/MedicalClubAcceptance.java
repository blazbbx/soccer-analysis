package com.example.footballanalysis.model.db;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * The family accepted this club's privacy notice for this child (docs/tervek/sportorvosi-egyszerusites.md, 6. szelet).
 * A club sees the child's certificate only with this row: the certificate belongs to the child, the acceptance to the
 * child and the club. Written at a submission for every club whose notice was shown, at a club's own entry for that
 * club, and by the one-click acceptance on the profile. {@code noticeVersion} is kept as proof; a newer notice does
 * not undo the acceptance.
 */
@Entity
@Table(name = "medical_club_acceptances")
@Getter
@Setter
@NoArgsConstructor
public class MedicalClubAcceptance {

    @EmbeddedId
    private MedicalClubAcceptanceId id;

    /** The notice version the family accepted. Null: inferred from a certificate before acceptances were recorded, version unknown. */
    @Column(name = "notice_version")
    private Integer noticeVersion;

    @Column(name = "accepted_at", nullable = false)
    private Instant acceptedAt;

    @Column(name = "accepted_by_user_id")
    private UUID acceptedByUserId;
}
