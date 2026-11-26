import { ApiError } from "./api";

/** O que pode ficar guardado no estado de erro: texto simples ou o erro original. */
export type ErrorValue = string | Error;

export interface DescribedError {
  message: string;
  /** Texto técnico para o botão "Detalhes"; vazio quando não há nada a mostrar. */
  details: string;
  requestId: string;
}

const detailLabels: Record<string, string> = {
  requestId: "Código do erro",
  timestamp: "Data/hora",
  method: "Método",
  path: "Endereço",
  status: "Status HTTP",
  statusText: "Texto do status",
  code: "Código interno",
  exception: "Exceção",
  technicalMessage: "Mensagem técnica",
  apiUrl: "Servidor configurado",
  page: "Página",
  response: "Resposta",
};

function formatDetails(details: Record<string, unknown>) {
  const lines: string[] = [];
  for (const [key, value] of Object.entries(details)) {
    if (value === undefined || value === null || value === "") continue;
    if (key === "stack" && Array.isArray(value)) {
      lines.push("Pilha de chamadas:", ...value.map((l) => `  ${l}`));
      continue;
    }
    const label = detailLabels[key] ?? key;
    lines.push(
      typeof value === "object"
        ? `${label}: ${JSON.stringify(value, null, 2)}`
        : `${label}: ${String(value)}`,
    );
  }
  return lines.join("\n");
}

export function describeError(error: unknown): DescribedError {
  if (!error) return { message: "", details: "", requestId: "" };
  if (typeof error === "string")
    return { message: error, details: "", requestId: "" };
  if (error instanceof ApiError) {
    const extra = error.fields.length
      ? `\nCampos com problema:\n${error.fields
          .map((f) => `  ${f.field} (${f.label}): ${f.problem}`)
          .join("\n")}`
      : "";
    return {
      message: error.message,
      details:
        formatDetails({
          ...(error.code && !error.details.code ? { code: error.code } : {}),
          ...error.details,
        }) + extra,
      requestId: error.requestId,
    };
  }
  if (error instanceof Error)
    return {
      // Erro do próprio navegador/código da página: a mensagem original costuma
      // ser técnica (ex.: "Cannot read properties of undefined").
      message:
        error.message &&
        !["TypeError", "ReferenceError", "SyntaxError", "RangeError"].includes(
          error.name,
        )
          ? error.message
          : "Ocorreu um erro inesperado nesta tela. Atualize a página e tente novamente; se continuar, envie os detalhes ao responsável pelo sistema.",
      details: formatDetails({
        exception: error.name,
        technicalMessage: error.message,
        timestamp: new Date().toISOString(),
        page: window.location.pathname,
        stack: error.stack
          ?.split("\n")
          .slice(1, 10)
          .map((l) => l.trim()),
      }),
      requestId: "",
    };
  return {
    message: "Ocorreu um erro inesperado. Atualize a página e tente novamente.",
    details: String(error),
    requestId: "",
  };
}
