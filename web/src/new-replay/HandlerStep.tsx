import type { Image } from '../api/images';
import { Label } from '../design/Label';
import { SelectField } from '../design/SelectField';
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
      <SelectField
        id="handler"
        label="Handler"
        value={handler ?? ''}
        disabled={!image}
        adornment={isKept && <Label tone="accent">Kept</Label>}
        hint={
          image
            ? `${counted(image.handlers.length, 'handler')} in this image.`
            : 'The handlers are listed once the image is found.'
        }
        onChange={(event) => {
          onHandler(event.target.value);
        }}
      >
        <option value="" disabled>
          Pick a handler
        </option>
        {image?.handlers.map((name) => (
          <option key={name}>{name}</option>
        ))}
      </SelectField>
    </FormStep>
  );
}
