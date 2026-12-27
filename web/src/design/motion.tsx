import { animate, motion, useReducedMotion, type Variants } from 'motion/react';
import {
  useEffect,
  useRef,
  useState,
  type ComponentProps,
  type ComponentPropsWithoutRef,
  type ReactNode,
} from 'react';
import { formatCount } from '../words';

/** The one place the feel of the pages is set, so every page moves the same way. */
export const duration = { fast: 0.12, base: 0.22, slow: 0.6, count: 0.8 } as const;
const easeOut = [0.22, 1, 0.36, 1] as const;

const STAGGER_SECONDS = 0.035;
const LAST_STAGGERED = 10;

/** When the part at an index of a list enters. Past the first few they enter together: a list can hold hundreds. */
export const entranceDelay = (index: number) => Math.min(index, LAST_STAGGERED) * STAGGER_SECONDS;

const rise: Variants = {
  hidden: { opacity: 0, y: 8 },
  shown: { opacity: 1, y: 0, transition: { duration: duration.base, ease: easeOut } },
};

const staggered: Variants = {
  hidden: {},
  shown: { transition: { delayChildren: entranceDelay } },
};

/** Nothing enters, grows or counts for a reader who asked for reduced motion. */
function useEntrance() {
  const reduced = useReducedMotion();
  return { initial: reduced ? false : 'hidden', animate: 'shown' } as const;
}

/** A page or a tab coming in. Give it a `key` to play again when the content changes. */
export function Entrance(div: ComponentPropsWithoutRef<typeof motion.div>) {
  return <motion.div variants={rise} {...useEntrance()} {...div} />;
}

const pop: Variants = {
  hidden: { opacity: 0, scale: 0.96, y: -4 },
  shown: { opacity: 1, scale: 1, y: 0, transition: { duration: duration.fast, ease: easeOut } },
};

/** A small panel that opens beside what was pressed. */
export function Pop(div: ComponentProps<typeof motion.div>) {
  return <motion.div variants={pop} {...useEntrance()} {...div} />;
}

export function StaggerList(div: ComponentPropsWithoutRef<typeof motion.div>) {
  return <motion.div variants={staggered} {...useEntrance()} {...div} />;
}

export function StaggerItem(div: ComponentPropsWithoutRef<typeof motion.div>) {
  return <motion.div variants={rise} {...div} />;
}

export function StaggerRows(tbody: ComponentPropsWithoutRef<typeof motion.tbody>) {
  return <motion.tbody variants={staggered} {...useEntrance()} {...tbody} />;
}

export function StaggerRow(tr: ComponentPropsWithoutRef<typeof motion.tr>) {
  return <motion.tr variants={rise} {...tr} />;
}

const growing = { duration: duration.slow, ease: easeOut } as const;

const growRight: Variants = {
  hidden: { scaleX: 0 },
  shown: { scaleX: 1, transition: growing },
};

const growUp: Variants = {
  hidden: { scaleY: 0 },
  shown: { scaleY: 1, transition: growing },
};

type FillProps = {
  /** From 0 to 1. */
  share: number;
  /** A column that grows up from the bottom of its track, not a bar that grows from the left. */
  upright?: boolean;
  className?: string;
  title?: string;
  children?: ReactNode;
};

/** A bar that grows to its share of the track. Later changes of the share are for CSS to ease. */
export function Fill({ share, upright = false, className, title, children }: FillProps) {
  const size = `${Math.min(1, Math.max(0, share)) * 100}%`;
  return (
    <motion.span
      className={className}
      title={title}
      style={upright ? { height: size, originY: 1 } : { width: size, originX: 0 }}
      variants={upright ? growUp : growRight}
      {...useEntrance()}
    >
      {children}
    </motion.span>
  );
}

type ArcProps = {
  /** The radius of the circle the arc lies on. */
  radius: number;
  /** Where the arc starts and how much of the circle it takes, both from 0 to 1. */
  from: number;
  share: number;
  stroke: string;
  strokeWidth: number;
};

/** One arc of a ring, drawn clockwise from its start as it enters. */
export function Arc({ radius, from, share, stroke, strokeWidth }: ArcProps) {
  const around = 2 * Math.PI * radius;
  return (
    <motion.circle
      r={radius}
      fill="none"
      stroke={stroke}
      strokeWidth={strokeWidth}
      strokeDashoffset={-from * around}
      variants={{
        hidden: { strokeDasharray: `0 ${around}` },
        shown: { strokeDasharray: `${share * around} ${around}`, transition: growing },
      }}
      {...useEntrance()}
    />
  );
}

type CountUpProps = {
  value: number;
  format?: (value: number) => string;
};

/** A number that counts from what it showed before to its new value. */
export function CountUp({ value, format = formatCount }: CountUpProps) {
  const reduced = useReducedMotion();
  const [counted, setCounted] = useState(0);
  const from = useRef(0);

  useEffect(() => {
    if (reduced) return;
    const counting = animate(from.current, value, {
      duration: duration.count,
      ease: easeOut,
      onUpdate: (latest) => {
        from.current = latest;
        setCounted(Math.round(latest));
      },
    });
    return () => {
      counting.stop();
    };
  }, [value, reduced]);

  return <span>{format(reduced ? value : counted)}</span>;
}
