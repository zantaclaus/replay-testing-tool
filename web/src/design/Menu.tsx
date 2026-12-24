import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { Link, type To } from 'react-router';
import { IconButton } from './IconButton';
import styles from './Menu.module.css';

export type MenuItem = { label: string } & ({ to: To } | { onSelect: () => void });

type Props = {
  /** What the button opens, for screen readers: `Actions for e7a24c90`. */
  label: string;
  icon: ReactNode;
  items: MenuItem[];
};

type Place = { top: number; right: number };

/** A round button that opens a short list of actions. */
export function Menu({ label, icon, items }: Props) {
  const [place, setPlace] = useState<Place>();
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLDivElement>(null);
  const listId = useId();
  const open = place !== undefined;

  useEffect(() => {
    if (!open) return;
    const close = () => {
      setPlace(undefined);
    };
    const closeWhenOutside = (event: MouseEvent) => {
      const target = event.target as Node;
      if (!list.current?.contains(target) && !button.current?.contains(target)) close();
    };
    list.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus({ preventScroll: true });
    document.addEventListener('mousedown', closeWhenOutside);
    // The list is placed once, where the button was, so it must not outlive a scroll or a resize.
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('mousedown', closeWhenOutside);
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  const toggle = () => {
    if (open || !button.current) {
      setPlace(undefined);
      return;
    }
    const box = button.current.getBoundingClientRect();
    setPlace({ top: box.bottom + 4, right: window.innerWidth - box.right });
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.key === 'Escape' || event.key === 'Tab') {
      setPlace(undefined);
      button.current?.focus();
      return;
    }
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    event.preventDefault();
    const choices = [...event.currentTarget.querySelectorAll<HTMLElement>('[role="menuitem"]')];
    const step = event.key === 'ArrowDown' ? 1 : -1;
    const next = choices.indexOf(document.activeElement as HTMLElement) + step;
    choices[(next + choices.length) % choices.length]?.focus();
  };

  return (
    <>
      <IconButton
        ref={button}
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? listId : undefined}
        onClick={toggle}
      >
        {icon}
      </IconButton>
      {open &&
        // The list hangs from the body, fixed to the window, so that a scrolling table cannot cut it off.
        createPortal(
          <div
            ref={list}
            id={listId}
            role="menu"
            aria-label={label}
            className={styles.list}
            style={place}
            onKeyDown={onKeyDown}
          >
            {items.map((item) =>
              'to' in item ? (
                <Link key={item.label} to={item.to} role="menuitem" className={styles.item}>
                  {item.label}
                </Link>
              ) : (
                <button
                  key={item.label}
                  type="button"
                  role="menuitem"
                  className={styles.item}
                  onClick={() => {
                    setPlace(undefined);
                    button.current?.focus();
                    item.onSelect();
                  }}
                >
                  {item.label}
                </button>
              ),
            )}
          </div>,
          document.body,
        )}
    </>
  );
}
