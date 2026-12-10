import { useEffect, useState, type UIEvent } from "react";
import {
  Autocomplete,
  Button,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  TextField,
  Typography,
} from "@mui/material";
import { useInfiniteQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { useAddCamera, getListCamerasQueryKey } from "../../../api/generated/cameras/cameras";
import { getSearchQueryKey, search } from "../../../api/generated/lens-catalog/lens-catalog";
import type { CameraResponse } from "../../../api/generated/model/cameraResponse";
import type { LensCatalogEntryResponse } from "../../../api/generated/model/lensCatalogEntryResponse";

const SEARCH_DEBOUNCE_MS = 300;
const PAGE_SIZE = 20;
// The next page is requested this close to the bottom of the list, in pixels.
const LOAD_MORE_THRESHOLD_PX = 80;

interface AddCameraDialogProps {
  open: boolean;
  onClose: () => void;
  onCameraAdded: (camera: CameraResponse) => void;
}

const entryLabel = (entry: LensCatalogEntryResponse) =>
  [entry.maker, entry.model].filter(Boolean).join(" ");

export const AddCameraDialog = ({ open, onClose, onCameraAdded }: AddCameraDialogProps) => {
  const { t } = useTranslation();
  const queryClient = useQueryClient();

  const [inputValue, setInputValue] = useState("");
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<LensCatalogEntryResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const handle = setTimeout(() => setQuery(inputValue.trim()), SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(handle);
  }, [inputValue]);

  // Only fetched while the dialog is open; further pages load as the list is scrolled.
  const { data, isFetching, fetchNextPage, hasNextPage, isFetchingNextPage } = useInfiniteQuery({
    queryKey: [...getSearchQueryKey({ query }), "infinite"],
    queryFn: ({ pageParam, signal }) => search({ query, page: pageParam, size: PAGE_SIZE }, { signal }),
    initialPageParam: 0,
    getNextPageParam: (lastPage) => (lastPage.last ? undefined : (lastPage.number ?? 0) + 1),
    enabled: open,
  });
  const options = data?.pages.flatMap((page) => page.content ?? []) ?? [];

  const handleListScroll = (event: UIEvent<HTMLElement>) => {
    const list = event.currentTarget;
    const nearBottom = list.scrollTop + list.clientHeight >= list.scrollHeight - LOAD_MORE_THRESHOLD_PX;
    if (nearBottom && hasNextPage && !isFetchingNextPage) {
      void fetchNextPage();
    }
  };

  const { mutate: addCamera, isPending } = useAddCamera();

  const reset = () => {
    setInputValue("");
    setQuery("");
    setSelected(null);
    setError(null);
  };

  const handleClose = () => {
    if (isPending) return;
    reset();
    onClose();
  };

  const handleAdd = () => {
    if (!selected?.id) return;
    setError(null);
    addCamera(
      { data: { catalogEntryId: selected.id } },
      {
        onSuccess: (camera) => {
          void queryClient.invalidateQueries({ queryKey: getListCamerasQueryKey() });
          reset();
          onCameraAdded(camera);
        },
        onError: () => setError(t("upload.camera.add-error")),
      },
    );
  };

  return (
    <Dialog open={open} onClose={handleClose} maxWidth="sm" fullWidth>
      <DialogTitle>{t("upload.camera.add-title")}</DialogTitle>
      <DialogContent sx={{ display: "flex", flexDirection: "column", gap: 2, pt: 1 }}>
        <Typography variant="body2" color="text.secondary">
          {t("upload.camera.add-hint")}
        </Typography>
        <Autocomplete
          options={options}
          value={selected}
          onChange={(_, value) => setSelected(value)}
          inputValue={inputValue}
          onInputChange={(_, value) => setInputValue(value)}
          filterOptions={(x) => x}
          getOptionLabel={entryLabel}
          isOptionEqualToValue={(a, b) => a.id === b.id}
          getOptionKey={(option) => option.id ?? entryLabel(option)}
          loading={isFetching && options.length === 0}
          slotProps={{ listbox: { onScroll: handleListScroll } }}
          noOptionsText={t("upload.camera.no-results")}
          loadingText={t("upload.camera.searching")}
          renderOption={({ key, ...props }, option) => (
            <li key={key} {...props}>
              <div>
                <Typography variant="body2">{entryLabel(option)}</Typography>
                {option.lensModel && (
                  <Typography variant="caption" color="text.secondary">
                    {option.lensModel}
                  </Typography>
                )}
              </div>
            </li>
          )}
          renderInput={(params) => (
            <TextField
              {...params}
              autoFocus
              label={t("upload.camera.search-label")}
              slotProps={{
                input: {
                  ...params.InputProps,
                  endAdornment: (
                    <>
                      {isFetching ? <CircularProgress color="inherit" size={18} /> : null}
                      {params.InputProps.endAdornment}
                    </>
                  ),
                },
              }}
            />
          )}
        />
        {error && (
          <Typography color="error" variant="body2">
            {error}
          </Typography>
        )}
      </DialogContent>
      <DialogActions sx={{ px: 3, py: 2 }}>
        <Button onClick={handleClose} color="inherit" disabled={isPending}>
          {t("common.cancel")}
        </Button>
        <Button onClick={handleAdd} variant="contained" disabled={!selected || isPending}>
          {t("upload.camera.add")}
        </Button>
      </DialogActions>
    </Dialog>
  );
};
