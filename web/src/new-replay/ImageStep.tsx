import { useQuery } from '@tanstack/react-query';
import { errorMessage } from '../api/errorMessage';
import type { Image } from '../api/images';
import { imagesQuery } from '../api/queries';
import { Notice } from '../design/Notice';
import { PickField, type PickOption } from '../design/PickField';
import { RetryNotice } from '../design/RetryNotice';
import text from '../design/text.module.css';
import { localDate, localTime } from '../time/instant';
import { counted, short } from '../words';
import { FormStep } from './FormStep';
import { isImageReference } from './imageReference';
import type { ImageLookup } from './useImageLookup';

type Props = {
  reference: string;
  onReference: (reference: string) => void;
  lookup: ImageLookup;
  /** What is wrong with the reference as typed, if anything. */
  problem?: string;
};

export function ImageStep({ reference, onReference, lookup, problem }: Props) {
  const { data, error, isPending } = useQuery(imagesQuery);
  const picked = reference.trim();
  const malformed = picked !== '' && !isImageReference(picked);
  const tagged = (data?.images ?? []).filter(isTagged);
  return (
    <FormStep
      number={1}
      title="Image"
      lead="The image whose code is replayed: pick a pull request image or type a commit."
      done={lookup.image !== undefined}
    >
      <PickField
        id="image"
        label="Image"
        searchLabel="Search images"
        searchPlaceholder={
          tagged.length > 0
            ? `Search ${counted(tagged.length, 'image')} or type a commit`
            : 'Type a commit'
        }
        placeholder="Pick an image or type a commit"
        options={optionsOf(tagged, picked)}
        typed={{
          offer: (typed) => `Use ${typed.startsWith('PR-') ? 'tag' : 'commit'} ${typed}`,
          isWhole: isImageReference,
        }}
        whenEmpty={
          isPending
            ? 'Listing the pull request images…'
            : 'No pull request image is listed. Type a commit.'
        }
        value={picked}
        invalid={malformed}
        hint={malformed ? problem : undefined}
        onChange={onReference}
      />
      {error && (
        <Notice tone="neutral">
          The pull request images could not be listed. A commit can still be typed.
        </Notice>
      )}
      <LookupLine lookup={lookup} />
    </FormStep>
  );
}

type TaggedImage = Image & { tag: string };

const isTagged = (image: Image): image is TaggedImage => !!image.tag;

/** The pull request images, and before them the reference in use when it is not one of their tags. */
function optionsOf(tagged: TaggedImage[], picked: string): PickOption[] {
  const images = tagged.map((image) => ({
    value: image.tag,
    label: image.tag,
    detail: (
      <>
        <span className={text.mono}>{short(image.pin.commit)}</span> · built{' '}
        {localDate(image.builtAt)} {localTime(image.builtAt)}, your time
      </>
    ),
  }));
  const isListed = picked === '' || tagged.some((image) => image.tag === picked);
  return isListed ? images : [{ value: picked, label: picked, mono: true }, ...images];
}

function LookupLine({ lookup }: { lookup: ImageLookup }) {
  if (lookup.image)
    return (
      <Notice tone="good">
        Image of {short(lookup.image.pin.commit)} found,{' '}
        {counted(lookup.image.handlers.length, 'handler')}.
      </Notice>
    );
  if (lookup.error)
    return <RetryNotice onRetry={lookup.retry}>{errorMessage(lookup.error)}</RetryNotice>;
  if (lookup.isLooking) return <Notice tone="neutral">Looking for the image…</Notice>;
  return null;
}
