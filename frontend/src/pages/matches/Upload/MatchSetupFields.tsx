import { Checkbox, FormControlLabel, MenuItem, TextField } from "@mui/material";
import { useTranslation } from "react-i18next";
import { UploadMatchRequestPitchType } from "../../../api/generated/model/uploadMatchRequestPitchType";
import { UploadMatchRequestVenueType } from "../../../api/generated/model/uploadMatchRequestVenueType";
import { CameraPicker } from "./CameraPicker";

export type PitchType = UploadMatchRequestPitchType;
export type VenueType = UploadMatchRequestVenueType;

export interface MatchSetupValue {
  pitchType: PitchType;
  venueType: VenueType;
  hasFisheyeLens: boolean;
  cameraId: string | null;
}

export const DEFAULT_MATCH_SETUP: MatchSetupValue = {
  pitchType: UploadMatchRequestPitchType.FOOTBALL,
  venueType: UploadMatchRequestVenueType.OUTDOOR,
  hasFisheyeLens: false,
  cameraId: null,
};

interface MatchSetupFieldsProps {
  value: MatchSetupValue;
  onChange: (value: MatchSetupValue) => void;
  disabled?: boolean;
}

export const MatchSetupFields = ({ value, onChange, disabled }: MatchSetupFieldsProps) => {
  const { t } = useTranslation();

  return (
    <>
      <TextField
        select
        label={t("upload.pitch-type.label")}
        value={value.pitchType}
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
        label={t("upload.venue-type.label")}
        value={value.venueType}
        onChange={(e) => onChange({ ...value, venueType: e.target.value as VenueType })}
        fullWidth
        disabled={disabled}
      >
        <MenuItem value={UploadMatchRequestVenueType.INDOOR}>{t("upload.venue-type.indoor")}</MenuItem>
        <MenuItem value={UploadMatchRequestVenueType.OUTDOOR}>{t("upload.venue-type.outdoor")}</MenuItem>
      </TextField>

      <FormControlLabel
        control={
          <Checkbox
            checked={value.hasFisheyeLens}
            onChange={(e) =>
              onChange({
                ...value,
                hasFisheyeLens: e.target.checked,
                cameraId: e.target.checked ? value.cameraId : null,
              })
            }
            disabled={disabled}
          />
        }
        label={t("upload.fisheye")}
      />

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
