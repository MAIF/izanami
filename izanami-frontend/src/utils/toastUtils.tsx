import toast from "react-hot-toast";

export function successToast(message: string, id?: string) {
  toast(
    <div className="d-flex align-items-center">
      {message}
      <button
        onClick={() => toast.dismiss(id ?? message)}
        className="btn btn-sm ms-3 me-0 toast-notification__dismiss"
      >
        X
      </button>
    </div>,
    {
      id: id ?? message,
      icon: <i className="fa-solid fa-check toast-notification__icon" aria-hidden></i>,
      className: "toast-notification toast-notification--success",
    },
  );
}

export function errorToast(message: string, id?: string) {
  toast.error(
    <div className="d-flex align-items-center">
      {message}
      <button
        onClick={() => toast.dismiss(id ?? message)}
        className="btn btn-sm ms-3 me-0 toast-notification__dismiss"
      >
        X
      </button>
    </div>,
    {
      id: id ?? message,
      icon: <i className="fa-solid fa-circle-exclamation toast-notification__icon" aria-hidden></i>,
      className: "toast-notification toast-notification--error",
    },
  );
}
