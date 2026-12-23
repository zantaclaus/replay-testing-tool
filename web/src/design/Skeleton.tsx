import styles from './Skeleton.module.css';

type Props = {
  width?: number | string;
  height?: number;
  /** A circle or a rounded square, for where an icon will be. */
  radius?: number | string;
};

/** A grey shape that holds the place of content that is loading. */
export function Skeleton({ width = '100%', height = 14, radius = 6 }: Props) {
  return (
    <span
      className={styles.skeleton}
      style={{ width, height, borderRadius: radius }}
      aria-hidden="true"
    />
  );
}
