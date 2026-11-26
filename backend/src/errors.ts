import {
  Catch,
  ExceptionFilter,
  ArgumentsHost,
  HttpException,
  Logger,
} from "@nestjs/common";
import { randomBytes } from "node:crypto";
import type { Request, Response } from "express";
import { EntityNotFoundError, QueryFailedError } from "typeorm";

/**
 * Formato único de erro da API.
 * - `message`: texto para o usuário final (o quê aconteceu, por quê e o que fazer).
 * - `code` e `requestId`: permitem localizar o caso no log do servidor.
 * - `details`: informações técnicas, exibidas pelo botão "Detalhes" dos clientes.
 *   Nunca inclui o corpo recebido, senhas, tokens ou parâmetros de SQL.
 */
export interface ErrorBody {
  statusCode: number;
  code: string;
  message: string;
  requestId: string;
  fields?: { field: string; label: string; problem: string }[];
  details: {
    requestId: string;
    timestamp: string;
    method: string;
    path: string;
    status: number;
    code: string;
    exception: string;
    technicalMessage: string;
    database?: {
      sqlState?: string;
      constraint?: string;
      table?: string;
      column?: string;
    };
    stack?: string[];
  };
  [extra: string]: unknown;
}

const statusDefaults: Record<number, { code: string; message: string }> = {
  400: {
    code: "BAD_REQUEST",
    message:
      "Os dados enviados não puderam ser processados. Confira os campos e tente novamente.",
  },
  401: {
    code: "UNAUTHENTICATED",
    message:
      "Sua sessão expirou ou não é mais válida. Entre novamente para continuar.",
  },
  403: {
    code: "FORBIDDEN",
    message:
      "Seu usuário não tem permissão para esta ação. Peça ao administrador para liberar o acesso, se necessário.",
  },
  404: {
    code: "NOT_FOUND",
    message:
      "O registro solicitado não foi encontrado. Ele pode ter sido excluído por outra pessoa ou a página está desatualizada; atualize e tente novamente.",
  },
  409: {
    code: "CONFLICT",
    message:
      "A operação não pôde ser concluída porque os dados mudaram ou entram em conflito com outro registro. Atualize a página e tente novamente.",
  },
  413: {
    code: "PAYLOAD_TOO_LARGE",
    message:
      "O arquivo ou os dados enviados são maiores do que o permitido. Reduza o tamanho e tente novamente.",
  },
  415: {
    code: "UNSUPPORTED_MEDIA_TYPE",
    message: "O tipo de arquivo enviado não é aceito por esta operação.",
  },
  429: {
    code: "TOO_MANY_REQUESTS",
    message:
      "Foram feitas muitas tentativas em pouco tempo. Aguarde cerca de um minuto e tente novamente.",
  },
  500: {
    code: "INTERNAL_ERROR",
    message:
      "Ocorreu um erro inesperado no servidor e a operação não foi concluída. Tente novamente; se o problema continuar, informe o código do erro ao responsável pelo sistema.",
  },
  503: {
    code: "SERVICE_UNAVAILABLE",
    message:
      "O servidor está temporariamente ocupado ou indisponível. Aguarde alguns segundos e tente novamente.",
  },
};

function defaultsFor(status: number) {
  return (
    statusDefaults[status] ??
    (status >= 500 ? statusDefaults[500] : statusDefaults[400])
  );
}

/** Textos padrão do Nest/Express/Multer (em inglês) que não servem ao usuário. */
const frameworkMessages: [RegExp, string][] = [
  [
    /^Cannot (GET|POST|PUT|PATCH|DELETE) /,
    "Este endereço da API não existe. A página ou o aplicativo podem estar desatualizados; atualize-os e tente novamente.",
  ],
  [
    /^File too large$/i,
    "O arquivo enviado é maior do que o permitido (até 8 MB). Reduza o tamanho e tente novamente.",
  ],
  [
    /^(Unexpected field|Too many (files|parts|fields))/i,
    "O envio contém arquivos ou campos a mais. Envie apenas um arquivo por vez.",
  ],
  [
    /^Multipart: Boundary not found$/i,
    "O arquivo não foi enviado corretamente. Selecione-o de novo e tente outra vez.",
  ],
];
const englishStatusText =
  /^(Bad Request|Unauthorized|Forbidden|Not Found|Conflict|Payload Too Large|Unsupported Media Type|Too Many Requests|Internal Server Error|Service Unavailable|Unprocessable Entity|Gone|Method Not Allowed|Not Acceptable|Request Timeout)$/i;

function uniqueMessage(constraint = "") {
  if (constraint.includes("email"))
    return "Já existe um usuário cadastrado com este e-mail. Use outro e-mail ou edite o usuário existente.";
  if (constraint.includes("patrimony"))
    return "Já existe um ativo com este número de patrimônio. Confira o número da etiqueta ou edite o ativo existente.";
  if (constraint.startsWith("units"))
    return "Já existe uma unidade com este código. Escolha outro código.";
  if (constraint.startsWith("locations"))
    return "Já existe uma localização com este código nesta unidade. Escolha outro código.";
  if (constraint.includes("reservation"))
    return "Este ativo já possui uma reserva em andamento. Conclua ou cancele a reserva atual antes de criar outra.";
  if (constraint.startsWith("inventory_items"))
    return "Este ativo já foi registrado neste inventário; o registro anterior foi mantido.";
  if (constraint.includes("primary_admin"))
    return "Já existe um administrador principal. Só pode haver um.";
  return "Já existe um registro com estes dados (patrimônio, código ou e-mail repetido). Confira os valores e tente novamente.";
}

interface Classified {
  status: number;
  code: string;
  message: string;
  technical: string;
  extra?: Record<string, unknown>;
  database?: ErrorBody["details"]["database"];
}

function classify(error: unknown): Classified {
  const type = (error as { type?: string })?.type;
  // Erros do body-parser: o texto original pode conter trechos do corpo recebido.
  if (type === "entity.parse.failed")
    return {
      status: 400,
      code: "INVALID_JSON",
      message:
        "JSON inválido: os dados enviados estão mal formatados e não puderam ser lidos. Atualize a página ou o aplicativo e tente novamente.",
      technical:
        "Falha ao interpretar o JSON do corpo da requisição (conteúdo omitido por segurança).",
    };
  if (type === "entity.too.large")
    return {
      status: 413,
      code: "PAYLOAD_TOO_LARGE",
      message:
        "Os dados enviados excedem o limite aceito pelo servidor. Envie menos itens por vez ou um arquivo menor.",
      technical: `Corpo da requisição acima do limite (${(error as { limit?: number }).limit ?? "?"} bytes).`,
    };
  if (error instanceof HttpException) {
    const status = error.getStatus();
    const response = error.getResponse();
    const body =
      typeof response === "string"
        ? { message: response }
        : (response as Record<string, unknown>);
    const {
      message: rawMessage,
      statusCode: _statusCode,
      error: _error,
      code,
      technical,
      ...extra
    } = body;
    const raw = Array.isArray(rawMessage)
      ? rawMessage.join("; ")
      : typeof rawMessage === "string"
        ? rawMessage
        : "";
    const fallback = defaultsFor(status);
    const translated = frameworkMessages.find(([pattern]) =>
      pattern.test(raw),
    )?.[1];
    const message =
      translated ??
      (!raw || englishStatusText.test(raw) ? fallback.message : raw);
    return {
      status,
      code: typeof code === "string" ? code : fallback.code,
      message,
      technical: [
        `${error.name}: ${raw || "(sem mensagem)"}`,
        typeof technical === "string" ? technical : "",
      ]
        .filter(Boolean)
        .join(" — "),
      extra,
    };
  }
  if (error instanceof EntityNotFoundError)
    return {
      status: 404,
      code: "NOT_FOUND",
      message: statusDefaults[404].message,
      technical: `${error.name}: ${error.message}`,
    };
  if (error instanceof QueryFailedError) {
    const driver = error.driverError as {
      code?: string;
      constraint?: string;
      table?: string;
      column?: string;
      detail?: string;
    };
    const sqlState = driver.code ?? "";
    const database = {
      sqlState,
      constraint: driver.constraint,
      table: driver.table,
      column: driver.column,
    };
    const technical = `${error.name} [SQLSTATE ${sqlState || "?"}]: ${error.message}`;
    const db = (status: number, code: string, message: string) => ({
      status,
      code,
      message,
      technical,
      database,
    });
    if (sqlState === "57014")
      return db(
        503,
        "DB_TIMEOUT",
        "A consulta demorou mais do que o permitido e foi interrompida. Use filtros mais específicos (unidade, localização, status ou período) e tente novamente.",
      );
    if (["55P03", "40P01", "40001"].includes(sqlState))
      return db(
        409,
        "DB_BUSY",
        "Estes registros estavam sendo alterados por outra operação ao mesmo tempo. Nada foi salvo; aguarde alguns segundos, atualize os dados e tente novamente.",
      );
    if (sqlState === "23505")
      return db(409, "DUPLICATE", uniqueMessage(driver.constraint));
    if (sqlState === "23503")
      return db(
        driver.detail?.includes("still referenced") ? 409 : 400,
        "REFERENCE_CONFLICT",
        driver.detail?.includes("still referenced")
          ? "Este registro não pode ser excluído porque está em uso por outros cadastros ou pelo histórico. Inative-o em vez de excluir."
          : "A unidade, localização, ativo ou usuário escolhido não existe mais. Atualize a página e selecione novamente.",
      );
    if (sqlState === "23514")
      return db(
        400,
        "RULE_VIOLATION",
        "Um dos valores informados não segue as regras do cadastro (por exemplo: status, condição de 1 a 5 ou valor negativo). Revise os dados.",
      );
    if (sqlState === "23502")
      return db(
        400,
        "MISSING_FIELD",
        "Faltou preencher uma informação obrigatória. Revise o formulário e tente novamente.",
      );
    if (sqlState === "22001")
      return db(
        400,
        "VALUE_TOO_LONG",
        "Um dos textos informados é maior do que o permitido. Abrevie o conteúdo e tente novamente.",
      );
    if (["22P02", "22007", "22008", "22003"].includes(sqlState))
      return db(
        400,
        "INVALID_VALUE",
        "Um dos valores recebidos tem formato inválido (identificador, data ou número). Se você abriu um link antigo, volte à lista e selecione o registro de novo.",
      );
    if (["57P01", "57P03", "53300", "08006", "08001"].includes(sqlState))
      return db(
        503,
        "DB_UNAVAILABLE",
        "O banco de dados está temporariamente indisponível. Aguarde alguns instantes e tente novamente; se continuar, verifique se o serviço do banco está em execução.",
      );
    return db(500, "DB_ERROR", statusDefaults[500].message);
  }
  const code = (error as { code?: string })?.code;
  if (
    ["ECONNREFUSED", "ETIMEDOUT", "ENOTFOUND", "ECONNRESET"].includes(
      code ?? "",
    ) ||
    /Connection terminated|connect ECONNREFUSED/i.test(
      (error as Error)?.message ?? "",
    )
  )
    return {
      status: 503,
      code: "DB_UNAVAILABLE",
      message:
        "O servidor não conseguiu se comunicar com o banco de dados. Aguarde alguns instantes e tente novamente; se continuar, verifique se o banco está em execução.",
      technical: `${(error as Error).name ?? "Error"} [${code ?? "?"}]: ${(error as Error).message}`,
    };
  const err = error instanceof Error ? error : new Error(String(error));
  return {
    status: 500,
    code: "INTERNAL_ERROR",
    message: statusDefaults[500].message,
    technical: `${err.name}: ${err.message}`,
  };
}

/** Código curto, fácil de ditar por telefone e de procurar no log. */
export function newRequestId() {
  return `E-${randomBytes(4).toString("hex").toUpperCase()}`;
}

export function buildErrorBody(
  error: unknown,
  request: Pick<Request, "method" | "originalUrl" | "url"> | undefined,
): ErrorBody {
  const c = classify(error);
  const requestId = newRequestId();
  const showStack = process.env.NODE_ENV !== "production";
  const stack =
    showStack && error instanceof Error && error.stack && c.status >= 500
      ? error.stack
          .split("\n")
          .slice(1, 12)
          .map((line) => line.trim())
      : undefined;
  return {
    ...(c.extra ?? {}),
    statusCode: c.status,
    code: c.code,
    message: c.message,
    requestId,
    details: {
      requestId,
      timestamp: new Date().toISOString(),
      method: request?.method ?? "?",
      // A query string fica de fora: pode carregar filtros com dados pessoais.
      path: (request?.originalUrl ?? request?.url ?? "?").split("?")[0],
      status: c.status,
      code: c.code,
      exception: error instanceof Error ? error.constructor.name : typeof error,
      technicalMessage: c.technical,
      ...(c.database ? { database: c.database } : {}),
      ...(stack ? { stack } : {}),
    },
  };
}

const logger = new Logger("API");

export function sendError(
  error: unknown,
  request: Request | undefined,
  response: Response,
) {
  const body = buildErrorBody(error, request);
  const { details } = body;
  const line = `[${details.requestId}] ${details.method} ${details.path} → ${details.status} ${details.code}: ${details.technicalMessage}`;
  if (details.status >= 500)
    logger.error(line, error instanceof Error ? error.stack : undefined);
  else logger.warn(line);
  response.setHeader("X-Request-Id", body.requestId);
  return response.status(body.statusCode).json(body);
}

@Catch()
export class ErrorsFilter implements ExceptionFilter {
  catch(error: unknown, host: ArgumentsHost) {
    const http = host.switchToHttp();
    return sendError(error, http.getRequest<Request>(), http.getResponse());
  }
}
