import { useQuery } from '@tanstack/react-query';
import { errorMessage } from '../api/errorMessage';
import type { Image } from '../api/images';
import { imagesQuery } from '../api/queries';
import { Notice } from '../design/Notice';
import { Skeleton } from '../design/Skeleton';
import text from '../design/text.module.css';
import { TextField } from '../design/TextField';
import { localDate, localTime } from '../time/instant';
import { counted, short } from '../words';
import { FormStep } from './FormStep';
import { isImageReference } from './imageReference';
import styles from './ImageStep.module.css';
import type { ImageLookup } from './useImageLookup';

type Props = {
  reference: string;
  onReference: (reference: string) => void;
  lookup: ImageLookup;
  /** What is wrong with the reference as typed, if anything. */
  problem?: string;
};

export function ImageStep({ reference, onReference, lookup, problem }: Props) {
  const malformed = reference.trim() !== '' && !isImageReference(reference.trim());
  return (
    <FormStep
      number={1}
      title="Image"
      lead="The image whose code is replayed: pick a pull request image or type a commit."
      done={lookup.image !== undefined}
    >
      <PullRequestImages picked={reference.trim()} onPick={onReference} />
      <TextField
        id="image"
        label="Commit, PR tag or pin"
        mono
        autoComplete="off"
        spellCheck={false}
        placeholder="7d3c0e5a"
        value={reference}
        invalid={malformed}
        hint={malformed ? problem : undefined}
        onChange={(event) => {
          onReference(event.target.value);
        }}
      />
      <LookupLine lookup={lookup} />
    </FormStep>
  );
}

function LookupLine({ lookup }: { lookup: ImageLookup }) {
  if (lookup.image)
    return (
      <Notice tone="good">
        Image of {short(lookup.image.pin.commit)} found,{' '}
        {counted(lookup.image.handlers.length, 'handler')}.
      </Notice>
    );
  if (lookup.error) return <Notice tone="bad">{errorMessage(lookup.error)}</Notice>;
  if (lookup.isLooking) return <Notice tone="neutral">Looking for the image…</Notice>;
  return null;
}

type PullRequestImagesProps = {
  picked: string;
  onPick: (tag: string) => void;
};

function PullRequestImages({ picked, onPick }: PullRequestImagesProps) {
  const { data, error } = useQuery(imagesQuery);
  if (error)
    return (
      <Notice tone="neutral">
        The pull request images could not be listed. A commit can still be typed.
      </Notice>
    );
  if (!data) return <Skeleton height={56} radius={8} />;
  const tagged = data.images.filter((image): image is Image & { tag: string } => !!image.tag);
  if (tagged.length === 0) return null;
  return (
    <div role="group" aria-label="Pull request images" className={styles.images}>
      {tagged.map((image) => (
        <button
          key={image.tag}
          type="button"
          aria-pressed={picked === image.tag}
          className={styles.image}
          onClick={() => {
            onPick(image.tag);
          }}
        >
          <span className={styles.tag}>{image.tag}</span>
          <span className={text.second}>
            <span className={text.mono}>{short(image.pin.commit)}</span> · built{' '}
            {localDate(image.builtAt)} {localTime(image.builtAt)}, your time
          </span>
        </button>
      ))}
    </div>
  );
}
