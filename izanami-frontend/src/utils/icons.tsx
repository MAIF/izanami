import * as React from "react";

export function GlobalContextIcon(props: { className?: string }) {
  return (
    <svg
      className={`icon-context ${props.className ? props.className : ""}`}
      height="1rem"
      viewBox="0 0 512 512"
    >
      <use xlinkHref="#global-context-icon"></use>
    </svg>
  );
}

export function StringIcon() {
  return (
    <svg className="string-icon" height="0.63rem" viewBox="0 0 8.3977594 4.1816964">
      <use xlinkHref="#string-icon"></use>
    </svg>
  );
}
