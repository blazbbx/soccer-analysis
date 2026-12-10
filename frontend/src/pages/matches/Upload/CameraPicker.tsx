import { useEffect, useState } from "react";
import { MenuItem, TextField } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useListCameras } from "../../../api/generated/cameras/cameras";
import type { CameraResponse } from "../../../api/generated/model/cameraResponse";
import { AddCameraDialog } from "./AddCameraDialog";

const ADD_CAMERA_VALUE = "__add-camera__";

interface CameraPickerProps {
  selectedCameraId: string | null;
  onSelect: (cameraId: string | null) => void;
  disabled?: boolean;
}

export const CameraPicker = ({ selectedCameraId, onSelect, disabled }: CameraPickerProps) => {
  const { t } = useTranslation();
  const { data: cameras = [], refetch } = useListCameras();
  const [dialogOpen, setDialogOpen] = useState(false);

  // A single camera is the obvious choice.
  useEffect(() => {
    if (!selectedCameraId && cameras.length === 1 && cameras[0].id) {
      onSelect(cameras[0].id);
    }
  }, [cameras, selectedCameraId, onSelect]);

  const handleChange = (value: string) => {
    if (value === ADD_CAMERA_VALUE) {
      setDialogOpen(true);
      return;
    }
    onSelect(value);
  };

  const handleCameraAdded = (camera: CameraResponse) => {
    setDialogOpen(false);
    void refetch();
    if (camera.id) onSelect(camera.id);
  };

  const knownSelection = cameras.some((c) => c.id === selectedCameraId);

  return (
    <>
      <TextField
        select
        label={t("upload.camera.label")}
        value={selectedCameraId ?? ""}
        onChange={(e) => handleChange(e.target.value)}
        fullWidth
        disabled={disabled}
      >
        {/* The just-added camera may be selected before the list refetch lands. */}
        {!knownSelection && selectedCameraId && (
          <MenuItem value={selectedCameraId} sx={{ display: "none" }} />
        )}
        {cameras.map((camera) => (
          <MenuItem key={camera.id} value={camera.id}>
            {camera.displayName}
          </MenuItem>
        ))}
        <MenuItem value={ADD_CAMERA_VALUE}>{t("upload.camera.add-option")}</MenuItem>
      </TextField>
      <AddCameraDialog
        open={dialogOpen}
        onClose={() => setDialogOpen(false)}
        onCameraAdded={handleCameraAdded}
      />
    </>
  );
};
