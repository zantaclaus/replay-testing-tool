import type { ComponentPropsWithoutRef } from 'react';
import { Link, type LinkProps } from 'react-router';
import styles from './Button.module.css';
import { classNames } from './classNames';

type Look = {
  variant?: 'dark' | 'outline' | 'danger';
  size?: 'small' | 'medium' | 'large';
};

const lookOf = ({ variant = 'dark', size = 'medium' }: Look, className?: string) =>
  classNames(styles.button, styles[variant], styles[size], className);

export function Button({
  variant,
  size,
  className,
  type = 'button',
  ...button
}: ComponentPropsWithoutRef<'button'> & Look) {
  return <button type={type} className={lookOf({ variant, size }, className)} {...button} />;
}

/** A link that looks like a button, for the actions that only go somewhere. */
export function ButtonLink({ variant, size, className, ...link }: LinkProps & Look) {
  return <Link className={lookOf({ variant, size }, className)} {...link} />;
}
