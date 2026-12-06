import { Tooltip } from "./Tooltip";

export function PrevisionalRightsPill({ user }: { user: string }) {
  return (
    <Tooltip
      id={user}
      iconClassName="fa-solid fa-triangle-exclamation"
      borderType="warning"
      ariaLabel="Provisional rights"
    >
      <span className="fw-normal">
        Rights for <span className="fw-bold">{user}</span> have been updated by a global right
        update.
        <br /> Rights displayed here are computed temporally and may change at user next connection.
      </span>
    </Tooltip>
  );
}
