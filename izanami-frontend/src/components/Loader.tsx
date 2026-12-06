import * as React from "react";

export function Loader(props: { message?: string }) {
  return (
    <>
      <div className="d-flex justify-content-center">
        <i className="fas fa-cog fa-spin loader__icon" />
      </div>
      {props.message && <h5 className="mt-3 text-center">{props.message}</h5>}
    </>
  );
}
