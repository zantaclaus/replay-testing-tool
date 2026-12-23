import type { ImagePin } from '../api/images';

const COMMIT = /^[0-9a-f]{8,40}$/i;
const TAG = /^PR-\d+$/;
const PIN = /^[0-9a-f]{40}@sha256:[0-9a-f]{64}$/i;

/** A commit of 8 to 40 hex characters, a `PR-<n>` tag, or a pin `<commit>@<digest>`. */
export const isImageReference = (text: string) =>
  [COMMIT, TAG, PIN].some((form) => form.test(text));

/** The reference that names exactly this image, whatever a tag points at later. */
export const pinReference = (pin: ImagePin) => `${pin.commit}@${pin.digest}`;
