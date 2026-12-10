import { FormControl, FormControlLabel, FormLabel, MenuItem, Radio, RadioGroup, TextField } from "@mui/material";
import { useTranslation } from "react-i18next";
import { UploadMatchRequestPitchType } from "../../../api/generated/model/uploadMatchRequestPitchType";
import { UploadMatchRequestVenueType } from "../../../api/generated/model/uploadMatchRequestVenueType";
import { CameraPicker } from "./CameraPicker";

export type PitchType = UploadMatchRequestPitchType;
export type VenueType = UploadMatchRequestVenueType;

// Every answer starts empty, so the user has to choose each one before uploading.
export interface MatchSetupValue {
  pitchType: PitchType | null;
  venueType: VenueType | null;
  hasFisheyeLens: boolean | null;
  cameraId: string | null;
}

export const DEFAULT_MATCH_SETUP: MatchSetupValue = {
  pitchType: null,
  venueType: null,
  hasFisheyeLens: null,
  cameraId: null,
};

export const isMatchSetupComplete = (value: MatchSetupValue): boolean =>
  value.pitchType !== null &&
  value.venueType !== null &&
  value.hasFisheyeLens !== null &&
  !(value.hasFisheyeLens && !value.cameraId);

interface MatchSetupFieldsProps {
  value: MatchSetupValue;
  onChange: (value: MatchSetupValue) => void;
  disabled?: boolean;
}

export const MatchSetupFields = ({ value, onChange, disabled }: MatchSetupFieldsProps) => {
  const { t } = useTranslation();

  const fisheyeAnswer = value.hasFisheyeLens === null ? "" : String(value.hasFisheyeLens);

  return (
    <>
      <TextField
        select
        required
        label={t("upload.pitch-type.label")}
        value={value.pitchType ?? ""}
        onChange={(e) => onChange({ ...value, pitchType: e.target.value as PitchType })}
        fullWidth
        disabled={disabled}
      >
        <MenuItem value={UploadMatchRequestPitchType.FUTSAL}>{t("upload.pitch-type.futsal")}</MenuItem>
        <MenuItem value={UploadMatchRequestPitchType.SMALL_SIDED}>{t("upload.pitch-type.small-sided")}</MenuItem>
        <MenuItem value={UploadMatchRequestPitchType.FOOTBALL}>{t("upload.pitch-type.football")}</MenuItem>
      </TextField>

      <TextField
        select
        required
        label={t("upload.venue-type.label")}
        value={value.venueType ?? ""}
        onChange={(e) => onChange({ ...value, venueType: e.target.value as VenueType })}
        fullWidth
        disabled={disabled}
      >
        <MenuItem value={UploadMatchRequestVenueType.INDOOR}>{t("upload.venue-type.indoor")}</MenuItem>
        <MenuItem value={UploadMatchRequestVenueType.OUTDOOR}>{t("upload.venue-type.outdoor")}</MenuItem>
      </TextField>

      <FormControl required disabled={disabled}>
        <FormLabel>{t("upload.fisheye")}</FormLabel>
        <RadioGroup
          row
          value={fisheyeAnswer}
          onChange={(e) => {
            const hasFisheyeLens = e.target.value === "true";
            onChange({ ...value, hasFisheyeLens, cameraId: hasFisheyeLens ? value.cameraId : null });
          }}
        >
          <FormControlLabel value="true" control={<Radio />} label={t("upload.fisheye-yes")} />
          <FormControlLabel value="false" control={<Radio />} label={t("upload.fisheye-no")} />
        </RadioGroup>
      </FormControl>

      {value.hasFisheyeLens && (
        <CameraPicker
          selectedCameraId={value.cameraId}
          onSelect={(cameraId) => onChange({ ...value, cameraId })}
          disabled={disabled}
        />
      )}
    </>
  );
};
