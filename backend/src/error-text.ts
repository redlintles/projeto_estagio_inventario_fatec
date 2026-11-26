import type { z } from "zod";

/** Nome legível dos campos aceitos pela API, usado nas mensagens de validação. */
export const fieldNames: Record<string, string> = {
  patrimony: "Patrimônio",
  description: "Descrição",
  group: "Grupo patrimonial",
  uniqueCode: "Código único",
  unitId: "Unidade",
  originUnit: "Unidade de origem",
  incorporationDate: "Data de incorporação",
  status: "Status",
  value: "Valor",
  assetId: "Ativo",
  assets: "Ativos selecionados",
  expectedVersion: "Versão do ativo",
  observedAt: "Data e hora da conferência",
  condition: "Condição",
  divergence: "Divergência",
  type: "Tipo",
  foundDescription: "Descrição do que foi encontrado",
  notes: "Observações",
  notFound: "Não encontrado",
  email: "E-mail",
  password: "Senha",
  name: "Nome",
  role: "Perfil",
  permissions: "Permissões",
  active: "Situação (ativo/inativo)",
  locationId: "Localização",
  newLocationId: "Nova localização",
  destinationUnitId: "Unidade de destino",
  targetId: "Destino",
  previousAssetId: "Ativo de referência",
  code: "Código",
  building: "Prédio",
  floor: "Andar",
  justification: "Justificativa",
  resolution: "Resolução",
  decisions: "Decisões",
  line: "Linha",
  fields: "Campos",
  field: "Campo",
  filters: "Filtros",
  action: "Ação",
  inventoryId: "Inventário",
  operationId: "Identificador da operação",
  dateFrom: "Data inicial",
  dateTo: "Data final",
  format: "Formato",
  offset: "Posição da página",
  limit: "Quantidade por página",
};

export function fieldLabel(path: readonly PropertyKey[]) {
  const names = path
    .filter((part) => typeof part === "string")
    .map((part) => fieldNames[part as string] ?? String(part));
  const index = path.find((part) => typeof part === "number");
  const label = names.at(-1) ?? "Valor informado";
  return typeof index === "number" ? `${label} (item ${index + 1})` : label;
}

type Issue = z.core.$ZodIssue & { input?: unknown };

const formatNames: Record<string, string> = {
  email: "um e-mail válido (ex.: nome@fatec.sp.gov.br)",
  uuid: "um registro existente — o identificador recebido não é válido",
  guid: "um registro existente — o identificador recebido não é válido",
  date: "uma data válida no formato AAAA-MM-DD",
  datetime: "uma data e hora válidas",
  url: "um endereço válido",
};

/** Explica, em português simples, o que está errado em um campo. */
export function describeIssue(issue: Issue): string {
  const last = issue.path.at(-1);
  switch (issue.code) {
    case "invalid_type":
      return issue.input === undefined || issue.input === null
        ? "é obrigatório e não foi informado"
        : `está em um formato que o sistema não aceita (esperado: ${typeNames[issue.expected] ?? issue.expected})`;
    case "too_small":
      if (issue.origin === "string")
        return Number(issue.minimum) <= 1
          ? "não pode ficar em branco"
          : `precisa ter pelo menos ${issue.minimum} caracteres`;
      if (issue.origin === "array" || issue.origin === "set")
        return `selecione pelo menos ${issue.minimum} item(ns)`;
      return `deve ser no mínimo ${issue.minimum}`;
    case "too_big":
      if (issue.origin === "string")
        return `pode ter no máximo ${issue.maximum} caracteres`;
      if (issue.origin === "array" || issue.origin === "set")
        return `aceita no máximo ${issue.maximum} item(ns) por vez`;
      return `deve ser no máximo ${issue.maximum}`;
    case "invalid_format":
      if (issue.format === "regex" && last === "value")
        return "use apenas números, com ponto e até duas casas decimais (ex.: 1500.00)";
      return formatNames[issue.format]
        ? `deve ser ${formatNames[issue.format]}`
        : "está em um formato inválido";
    case "invalid_value":
      return `deve ser uma das opções aceitas (${issue.values.map(String).join(", ")})`;
    case "not_multiple_of":
      return "precisa ser um número inteiro";
    case "unrecognized_keys":
      return `contém informações que o sistema não esperava (${issue.keys.join(", ")}). Atualize a página ou o aplicativo e tente novamente`;
    case "invalid_union":
      return "não corresponde a nenhum dos formatos aceitos";
    default:
      return issue.message;
  }
}

const typeNames: Record<string, string> = {
  string: "texto",
  number: "número",
  int: "número inteiro",
  boolean: "verdadeiro ou falso",
  array: "lista",
  object: "objeto",
  date: "data",
};

export function describeValidation(issues: readonly Issue[]) {
  const fields = issues.map((issue) => ({
    field: issue.path.map(String).join(".") || "(valor)",
    label: fieldLabel(issue.path),
    problem: describeIssue(issue),
    code: issue.code,
  }));
  const sentences = fields.slice(0, 5).map((f) => `${f.label} ${f.problem}`);
  const extra = fields.length > 5 ? ` (e mais ${fields.length - 5})` : "";
  const message =
    fields.length === 1
      ? `Não foi possível salvar: ${sentences[0]}.`
      : `Não foi possível salvar porque alguns dados precisam de correção: ${sentences.join("; ")}${extra}.`;
  return { message, fields };
}
