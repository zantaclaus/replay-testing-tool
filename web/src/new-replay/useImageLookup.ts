import { useQuery } from '@tanstack/react-query';
import type { Image } from '../api/images';
import type { ErrorWord } from '../api/errors';
import { ApiError } from '../api/http';
import { imageQuery } from '../api/queries';
import { isImageReference } from './imageReference';
import { useDebounced } from './useDebounced';

const TYPING_PAUSE_MILLIS = 300;

export type ImageLookup = {
  /** The image the reference names, once the tool has found it. */
  image?: Image;
  isLooking: boolean;
  error: unknown;
  /** Asks the tool again; nothing when the answer would be the same. */
  retry?: () => void;
};

/** What the tool says of the reference itself. Any other failure may be gone the next time. */
const ABOUT_THE_REFERENCE: ErrorWord[] = [
  'unknown image',
  'ambiguous commit',
  'invalid image reference',
  'not a replay image',
];

const isFinal = (error: unknown) =>
  error instanceof ApiError && ABOUT_THE_REFERENCE.includes(error.word);

/** Asks the tool which image a typed reference names, once the typing pauses on a well-formed one. */
export function useImageLookup(typed: string): ImageLookup {
  const reference = typed.trim();
  const settled = useDebounced(reference, TYPING_PAUSE_MILLIS);
  const wellFormed = isImageReference(reference);
  const lookup = useQuery({ ...imageQuery(settled), enabled: wellFormed && settled === reference });
  if (!wellFormed) return { isLooking: false, error: null };
  if (settled !== reference) return { isLooking: true, error: null };
  return {
    image: lookup.data,
    isLooking: lookup.isPending,
    error: lookup.error,
    retry: isFinal(lookup.error) ? undefined : () => void lookup.refetch(),
  };
}
