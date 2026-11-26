import React from "react";
import { describeError, ErrorValue } from "../errors";

/**
 * Mensagem de erro para o usuário, com o botão "Detalhes" que revela as
 * informações técnicas (para o desenvolvedor ou o suporte).
 */
export function ErrorNotice({
  error,
  suffix,
}: {
  error: ErrorValue | null | undefined;
  suffix?: string;
}) {
  const detailsId = React.useId();
  const [open, setOpen] = React.useState(false);
  const [copied, setCopied] = React.useState(false);
  const described = describeError(error);
  React.useEffect(() => {
    setOpen(false);
    setCopied(false);
  }, [error]);
  if (!described.message) return null;
  return (
    <div role="alert" className="error error-notice">
      <span className="error-notice-row">
        <span className="error-notice-message">
          {described.message}
          {suffix ? ` ${suffix}` : ""}
          {described.requestId && (
            <small className="error-notice-id">
              {" "}
              Código: {described.requestId}
            </small>
          )}
        </span>
        {described.details && (
          <button
            type="button"
            className="error-details-toggle"
            aria-expanded={open}
            aria-controls={detailsId}
            onClick={() => setOpen((v) => !v)}
          >
            {open ? "Ocultar detalhes" : "Detalhes"}
          </button>
        )}
      </span>
      {open && described.details && (
        <div className="error-details" id={detailsId}>
          <pre>{described.details}</pre>
          <button
            type="button"
            className="error-details-copy"
            onClick={() => {
              void navigator.clipboard
                ?.writeText(`${described.message}\n\n${described.details}`)
                .then(() => setCopied(true))
                .catch(() => setCopied(false));
            }}
          >
            {copied ? "Copiado" : "Copiar detalhes"}
          </button>
        </div>
      )}
    </div>
  );
}
