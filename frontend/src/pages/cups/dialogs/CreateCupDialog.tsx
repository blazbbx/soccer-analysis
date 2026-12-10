import { useEffect, useState } from "react";
import { Alert, TextField, Stack } from "@mui/material";
import { useTranslation } from "react-i18next";
import { FormDialog } from "../../../components/ui/FormDialog";
import { useDialogSubmit } from "./useDialogSubmit";

interface CreateCupDialogProps {
  open: boolean;
  onClose: () => void;
  onCreate: (name: string) => Promise<unknown>;
  /** Rename mode (2.6): the current name, the dialog title and the button label. */
  initialName?: string;
  title?: string;
  submitLabel?: string;
}

/** Cup name dialog: creates a cup, or renames one when `initialName` is given. */
export const CreateCupDialog = ({ open, onClose, onCreate, initialName, title, submitLabel }: CreateCupDialogProps) => {
  const { t } = useTranslation();
  const [name, setName] = useState(initialName ?? "");
  const [nameError, setNameError] = useState(false);
  const { saving, error, run, clearError } = useDialogSubmit();

  useEffect(() => {
    if (open) setName(initialName ?? "");
  }, [open, initialName]);

  const handleSubmit = async () => {
    if (name.trim() === "") {
      setNameError(true);
      return;
    }
    if (await run(() => onCreate(name.trim()))) {
      setName("");
      setNameError(false);
    }
  };

  const handleClose = () => {
    if (saving) return;
    setName("");
    setNameError(false);
    clearError();
    onClose();
  };

  return (
    <FormDialog
      open={open}
      title={title ?? t("cups.create-cup")}
      onClose={handleClose}
      onSubmit={handleSubmit}
      submitLabel={submitLabel ?? t("common.create")}
      saving={saving}
    >
      <Stack spacing={3} sx={{ mt: 1 }}>
        {error && <Alert severity="error">{error}</Alert>}
        <TextField
          fullWidth
          autoFocus
          label={t("cups.cup-name")}
          value={name}
          onChange={(e) => {
            setName(e.target.value);
            setNameError(false);
          }}
          error={nameError}
          helperText={nameError ? t("cups.name-error") : ""}
          variant="outlined"
        />
      </Stack>
    </FormDialog>
  );
};
