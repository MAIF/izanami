import React, { ReactElement } from "react";
import { Loader } from "./Loader";

export function Modal(props: {
  title?: string;
  visible: boolean;
  onClose: () => void;
  onConfirm?: () => void;
  closeButtonText?: string;
  confirmButtonText?: string;
  children: ReactElement | ReactElement[] | string;
  position?: "top" | "center";
  style?: React.CSSProperties;
  bodyClassName?: string;
  isLoading: boolean;
}) {
  const {
    visible,
    onClose,
    children,
    onConfirm,
    title,
    closeButtonText,
    confirmButtonText,
    position,
    style,
    bodyClassName,
  } = props;

  React.useEffect(() => {
    const close = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        props.onClose();
      }
    };
    window.addEventListener("keydown", close);
    return () => {
      window.removeEventListener("keydown", close);
    };
  }, []);

  return (
    <RawModal visible={visible} position={position}>
      <>
        {title && (
          <div className="modal-header">
            <h5 className="modal-title">{title}</h5>
          </div>
        )}
        <div className={`modal-body ${bodyClassName ?? ""}`} style={style}>
          {children}
        </div>

        <div className="modal-footer">
          <button
            type="button"
            className={`btn ${!closeButtonText && !onConfirm ? "btn-danger" : "btn--danger-light"}`}
            data-bs-dismiss="modal"
            onClick={() => onClose()}
          >
            {closeButtonText ? closeButtonText : onConfirm ? "Cancel" : "Close"}
          </button>
          {onConfirm &&
            (props?.isLoading ? (
              <Loader />
            ) : (
              <button
                type="button"
                className="btn btn-primary"
                onClick={onConfirm}
                aria-label="Confirm"
              >
                {confirmButtonText ? confirmButtonText : "Confirm"}
              </button>
            ))}
        </div>
      </>
    </RawModal>
  );
}

export function RawModal(props: {
  visible: boolean;
  children: ReactElement | ReactElement[] | string;
  position?: "top" | "center";
}) {
  const { visible, position, children } = props;

  return (
    <>
      <div
        id="modal"
        className="modal modal--overlay"
        tabIndex={-1}
        aria-hidden={visible ? "false" : "true"}
        style={{ display: visible ? "block" : "none" }}
      >
        <div
          className={`modal-dialog ${
            position === "top" ? "modal-dialog-start" : "modal-dialog-centered"
          } modal-lg ${visible ? "anim__upToBottom" : ""}`}
        >
          <div className="modal-content">{children}</div>
        </div>
      </div>
    </>
  );
}
