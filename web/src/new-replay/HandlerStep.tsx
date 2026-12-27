import type { Image } from '../api/images';
import { PickField } from '../design/PickField';
import { counted } from '../words';
import { FormStep } from './FormStep';

type Props = {
  /** Nothing until the image is found. */
  image?: Image;
  /** The handler picked, if the image has it. */
  handler?: string;
  /** The handler of the replay this one repeats. */
  kept?: string;
  onHandler: (handler: string) => void;
};

export function HandlerStep({ image, handler, kept, onHandler }: Props) {
  const isKept = handler !== undefined && handler === kept;
  return (
    <FormStep
      number={2}
      title="Handler"
      lead={
        isKept
          ? `From the image. ${handler} is kept from the earlier replay.`
          : 'From the image: the handlers it says it has.'
      }
      done={handler !== undefined}
    >
      <PickField
        id="handler"
        label="Handler"
        searchLabel="Search handlers"
        searchPlaceholder={image && `Search ${counted(image.handlers.length, 'handler')}`}
        placeholder="Pick a handler"
        options={(image?.handlers ?? []).map((name) => ({
          value: name,
          label: name,
          tag: name === kept ? 'Kept' : undefined,
        }))}
        value={handler ?? ''}
        disabled={!image}
        hint={
          image
            ? `${counted(image.handlers.length, 'handler')} in this image.`
            : 'The handlers are listed once the image is found.'
        }
        onChange={onHandler}
      />
    </FormStep>
  );
}
