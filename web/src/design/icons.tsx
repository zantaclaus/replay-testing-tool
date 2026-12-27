import type { ReactNode } from 'react';

type Props = { size?: number };

const icon = (drawing: ReactNode) =>
  function Icon({ size = 16 }: Props) {
    return (
      <svg width={size} height={size} viewBox="0 0 16 16" aria-hidden="true" fill="none">
        {drawing}
      </svg>
    );
  };

const stroke = {
  stroke: 'currentColor',
  strokeLinecap: 'round',
  strokeLinejoin: 'round',
} as const;

export const CheckIcon = icon(<path d="M3.5 8.5l3 3 6-7" {...stroke} strokeWidth={2} />);
export const PlusIcon = icon(<path d="M8 3v10M3 8h10" {...stroke} strokeWidth={2} />);
export const ChevronDownIcon = icon(<path d="M4 6l4 4 4-4" {...stroke} strokeWidth={1.6} />);
export const ChevronLeftIcon = icon(
  <path d="M10 3.5L5.5 8 10 12.5" {...stroke} strokeWidth={1.8} />,
);
export const ChevronRightIcon = icon(
  <path d="M6 3.5L10.5 8 6 12.5" {...stroke} strokeWidth={1.8} />,
);
export const SearchIcon = icon(
  <>
    <circle cx="7" cy="7" r="4.5" {...stroke} strokeWidth={1.6} />
    <path d="M10.5 10.5L14 14" {...stroke} strokeWidth={1.6} />
  </>,
);
export const DotsIcon = icon(
  <>
    <circle cx="8" cy="3.5" r="1.3" fill="currentColor" />
    <circle cx="8" cy="8" r="1.3" fill="currentColor" />
    <circle cx="8" cy="12.5" r="1.3" fill="currentColor" />
  </>,
);
export const WarningIcon = icon(
  <>
    <path d="M8 2.5l6 10.5H2z" {...stroke} strokeWidth={1.6} />
    <path d="M8 6.5v3M8 11.4v.1" {...stroke} strokeWidth={1.6} />
  </>,
);
export const CrossIcon = icon(<path d="M4.5 4.5l7 7M11.5 4.5l-7 7" {...stroke} strokeWidth={2} />);
export const AlertIcon = icon(<path d="M8 4v5M8 11.8v.2" {...stroke} strokeWidth={2} />);
export const InfoIcon = icon(<path d="M8 7v5M8 4.2v.1" {...stroke} strokeWidth={2} />);
export const LinkIcon = icon(
  <path
    d="M6.5 9.5l3-3M7 4.5l1.2-1.2a2.5 2.5 0 013.5 3.5L10.5 8M9 11.5l-1.2 1.2a2.5 2.5 0 01-3.5-3.5L5.5 8"
    {...stroke}
    strokeWidth={1.6}
  />,
);
export const ReplayIcon = icon(
  <path d="M3 8a5 5 0 109-3M12 2v3H9" {...stroke} strokeWidth={1.7} />,
);
export const ClockIcon = icon(
  <>
    <circle cx="8" cy="8" r="5.5" {...stroke} strokeWidth={1.5} />
    <path d="M8 5v3.2l2 1.3" {...stroke} strokeWidth={1.5} />
  </>,
);
export const SunIcon = icon(
  <>
    <circle cx="8" cy="8" r="2.8" {...stroke} strokeWidth={1.6} />
    <path
      d="M8 1.5v1.3M8 13.2v1.3M1.5 8h1.3M13.2 8h1.3M3.4 3.4l.9.9M11.7 11.7l.9.9M12.6 3.4l-.9.9M4.3 11.7l-.9.9"
      {...stroke}
      strokeWidth={1.6}
    />
  </>,
);
export const MoonIcon = icon(
  <path d="M13.5 9.4A5.8 5.8 0 016.6 2.5a5.8 5.8 0 106.9 6.9z" {...stroke} strokeWidth={1.6} />,
);
export const StopIcon = icon(
  <rect x="4" y="4" width="8" height="8" rx="1.5" fill="currentColor" />,
);
