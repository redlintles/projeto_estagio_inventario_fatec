export const apiUrl =
  (import.meta as unknown as { env: Record<string, string> }).env
    .VITE_API_URL ?? "http://localhost:3000/api";
export interface User {
  id: string;
  name: string;
  email: string;
  role: "ADMIN" | "PATRIMONIAL" | "CONSULTA";
  active?: boolean;
  permissions?: import("./permissions").Permission[] | null;
  primaryAdmin?: boolean;
}
export interface Asset {
  id: string;
  patrimony: string;
  description: string;
  group: string;
  uniqueCode: string;
  originUnit: string;
  incorporationDate: string;
  value: string;
  status: string;
  unitId: string | null;
  locationId: string | null;
  condition: number | null;
  version: number;
  availableAt: string | null;
}
export interface Location {
  id: string;
  code: string;
  description: string;
  building: string;
  floor: string;
  notes: string;
  unitId: string | null;
  active: boolean;
}
/** Rótulo das opções de localização: "{código} - {descrição}". */
export function locationLabel(
  location: Pick<Location, "code" | "description">,
) {
  return `${location.code} - ${location.description}`;
}
export interface Unit {
  id: string;
  code: string;
  name: string;
  email: string;
  active: boolean;
}
export interface Reservation {
  id: string;
  assetId: string;
  destinationUnitId: string;
  status: string;
}
export interface Movement {
  id: string;
  operation: string;
  createdAt: string;
  notes: string;
  userId: string;
  before: unknown;
  after: unknown;
}
export interface Photo {
  id: string;
  originalName: string;
}
export interface AssetDetail extends Asset {
  movements: Movement[];
  photos: Photo[];
  reservations: Reservation[];
}
export interface Inventory {
  id: string;
  locationId: string;
  status: string;
  startedAt: string;
  userId?: string;
  expectedIds?: string[];
  expectedAssets?: { id: string; patrimony: string; description: string }[];
  notFoundIds?: string[];
  missingIds?: string[];
  items?: { assetId: string; result: string }[];
}
export interface Divergence {
  id: string;
  assetId: string;
  type: string;
  foundDescription: string;
  notes: string;
  locationId: string;
  status: string;
  createdAt: string;
}
export interface ImportRow {
  line: number;
  incoming: Record<string, string>;
  current: Record<string, string> | null;
  differences: string[];
  errors: string[];
}
export interface ImportBatch {
  unitId?: string | null;
  unitName?: string | null;
  imported: number;
  unchanged: number;
  issues: { line: number; patrimony: string; errors: string[] }[];
  id: string;
  rows: ImportRow[];
  filename: string;
}
export const statusLabels: Record<string, string> = {
  I: "Incorporado",
  A: "Ativo",
  D: "Disponibilizado",
  B: "A baixar",
  T: "Transferido",
  X: "Baixado",
};
export const fieldLabels: Record<string, string> = {
  patrimony: "Patrimônio",
  description: "Descrição",
  group: "Grupo",
  uniqueCode: "Código único da planilha",
  originUnit: "Unidade de origem",
  incorporationDate: "Incorporação",
  value: "Valor R$",
  status: "Status",
  unitId: "Unidade cadastrada",
};
/** Campo apontado pela validação do servidor. */
export interface FieldProblem {
  field: string;
  label: string;
  problem: string;
}
/**
 * Erro devolvido pela API. `message` é o texto para o usuário; `details` traz
 * as informações técnicas exibidas no botão "Detalhes" (código, requisição,
 * exceção, SQLSTATE etc.).
 */
export class ApiError extends Error {
  constructor(
    message: string,
    public status: number,
    public details: Record<string, unknown> = {},
    public code = "",
    public requestId = "",
    public fields: FieldProblem[] = [],
  ) {
    super(message);
    this.name = "ApiError";
  }
}
function fallbackMessage(status: number) {
  if (status === 502 || status === 504)
    return "O servidor do sistema não respondeu a tempo (o serviço pode estar reiniciando ou desligado). Confira a conexão e tente novamente em alguns instantes.";
  if (status === 503)
    return "O servidor está temporariamente indisponível. Confira a conexão e tente novamente em alguns instantes.";
  if (status === 401)
    return "Sua sessão expirou. Entre novamente para continuar.";
  if (status === 404)
    return "O endereço solicitado não foi encontrado no servidor. Confira a conexão e se o sistema está atualizado.";
  return "Não foi possível concluir a solicitação porque o servidor devolveu uma resposta inesperada. Confira a conexão e tente novamente.";
}
async function responseError(
  response: Response,
  method: string,
  path: string,
): Promise<ApiError> {
  const data = await response.json().catch(() => null);
  const status = response.status ?? 0;
  if (typeof data?.message !== "string")
    return new ApiError(fallbackMessage(status), status, {
      status,
      statusText: response.statusText,
      method,
      path: `/${path.split("?")[0]}`,
      technicalMessage:
        "A resposta não veio no formato JSON da API (provavelmente HTML de um proxy, servidor web ou página de erro).",
      timestamp: new Date().toISOString(),
    });
  return new ApiError(
    data.message,
    status,
    typeof data.details === "object" && data.details
      ? data.details
      : { status, method, path: `/${path.split("?")[0]}`, response: data },
    typeof data.code === "string" ? data.code : "",
    typeof data.requestId === "string" ? data.requestId : "",
    Array.isArray(data.fields) ? data.fields : [],
  );
}
/** Falha antes de qualquer resposta: servidor desligado, rede, CORS, DNS. */
function networkError(error: unknown, method: string, path: string) {
  return new ApiError(
    "Não foi possível se comunicar com o servidor. Verifique se o computador está conectado à rede da unidade e se o servidor do sistema está ligado; depois tente novamente.",
    0,
    {
      status: 0,
      method,
      path: `/${path.split("?")[0]}`,
      apiUrl,
      exception: (error as Error)?.name ?? typeof error,
      technicalMessage: (error as Error)?.message ?? String(error),
      timestamp: new Date().toISOString(),
    },
    "NETWORK_ERROR",
  );
}
async function send(path: string, init: RequestInit) {
  try {
    return await fetch(`${apiUrl}/${path}`, init);
  } catch (error) {
    throw networkError(error, init.method ?? "GET", path);
  }
}

export async function request<T>(
  path: string,
  token: string,
  body?: unknown,
  method?: string,
): Promise<T> {
  const form = body instanceof FormData;
  const verb = method ?? (body ? "POST" : "GET");
  const response = await send(path, {
    method: verb,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(form ? {} : { "Content-Type": "application/json" }),
    },
    body: body ? (form ? body : JSON.stringify(body)) : undefined,
  });
  if (!response.ok) throw await responseError(response, verb, path);
  return response.json();
}
export async function download(path: string, token: string, filename: string) {
  const response = await send(path, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!response.ok) throw await responseError(response, "GET", path);
  const url = URL.createObjectURL(await response.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

export function formatMoney(value: string) {
  const [whole, cents = ""] = value.split(".");
  return `R$ ${BigInt(whole).toLocaleString("pt-BR")},${cents.padEnd(2, "0")}`;
}
