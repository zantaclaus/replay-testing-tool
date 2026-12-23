/** Joins the class names that are set. */
export const classNames = (...names: (string | false | undefined)[]) =>
  names.filter(Boolean).join(' ');
