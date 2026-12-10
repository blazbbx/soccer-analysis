import { useContext, useSyncExternalStore } from 'react';
import { AnnotationContext } from './annotationContext';
import type { AnnotationActions, AnnotationState, AnnotationStore } from './annotationStore';

export function useAnnotationStore(): AnnotationStore {
  const store = useContext(AnnotationContext);
  if (!store) throw new Error('Az annotation hookok az AnnotationProvideren belül használhatók');
  return store;
}

// The actions have to be called as methods (actions.undo(view)); the store consists of closures, so it can also be destructured.
export const useAnnotationActions = (): AnnotationActions => useAnnotationStore();

export function useAnnotationState(): AnnotationState {
  const store = useAnnotationStore();
  return useSyncExternalStore(store.subscribe, store.getState);
}
