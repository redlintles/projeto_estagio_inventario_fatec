import { BadRequestException } from "@nestjs/common";
import { inflateRawSync } from "node:zlib";
import * as XLSX from "xlsx";
import { assetInput } from "../validation";
import { describeIssue } from "../error-text";

export const headers: Record<string, string> = {
  NroPatrimonio: "patrimony",
  "Descrição do Bem": "description",
  "Grupo patrimonial": "group",
  "Código único": "uniqueCode",
  Unidade: "originUnit",
  "Data de Incorporação": "incorporationDate",
  Status: "status",
  "Valor R$": "value",
};
const legacy: Record<string, string> = {
  nro_patrimonio: "patrimony",
  descricao_bem: "description",
  grupo_patrimonial: "group",
  codigo_unico: "uniqueCode",
  unidade_origem: "originUnit",
  data_incorporacao: "incorporationDate",
  valor_bem: "value",
};
/** Erro de conteúdo da planilha, com texto já pensado para o usuário. */
export class SheetError extends Error {}
/** Nome da coluna como aparece na planilha, para apontar onde está o erro. */
const columnName = (key: string) =>
  Object.entries(headers).find(([, k]) => k === key)?.[0] ?? key;
const normalize = (s: string) =>
  s
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]/g, "");
const aliases = new Map(
  Object.entries({ ...headers, ...legacy }).map(([h, k]) => [normalize(h), k]),
);

// Validate real decompressed sizes before SheetJS opens OOXML. Never execute formulas or external links.
export function checkWorkbookSize(buffer: Buffer) {
  if (buffer.length > 8 * 1024 * 1024)
    throw new SheetError(
      `O arquivo tem ${(buffer.length / 1024 / 1024).toFixed(1)} MB e o limite é 8 MB. Remova abas, imagens ou linhas desnecessárias e envie novamente.`,
    );
  if (buffer.readUInt32LE(0) !== 0x04034b50) {
    if (
      !buffer
        .subarray(0, 8)
        .equals(Buffer.from([208, 207, 17, 224, 161, 177, 26, 225]))
    )
      throw new SheetError(
        "O arquivo enviado não é uma planilha do Excel. Salve-o como .xlsx (ou .xls) e envie novamente — arquivos CSV, ODS ou PDF não são aceitos.",
      );
    return;
  }
  let end = -1;
  for (
    let i = buffer.length - 22;
    i >= Math.max(0, buffer.length - 65557);
    i--
  ) {
    if (buffer.readUInt32LE(i) === 0x06054b50) {
      end = i;
      break;
    }
  }
  if (end < 0)
    throw new SheetError(
      "A planilha parece estar corrompida ou incompleta. Abra-a no Excel, salve novamente como .xlsx e reenvie.",
    );
  const count = buffer.readUInt16LE(end + 10);
  let offset = buffer.readUInt32LE(end + 16),
    total = 0;
  if (count > 512 || count === 0)
    throw new SheetError(
      "A planilha tem uma estrutura interna incomum (componentes demais ou nenhum). Copie os dados para uma planilha nova do Excel e envie novamente.",
    );
  for (let i = 0; i < count; i++) {
    if (buffer.readUInt32LE(offset) !== 0x02014b50)
      throw new SheetError(
        "A planilha parece estar corrompida. Abra-a no Excel, salve novamente como .xlsx e reenvie.",
      );
    const flags = buffer.readUInt16LE(offset + 8),
      method = buffer.readUInt16LE(offset + 10);
    const packed = buffer.readUInt32LE(offset + 20),
      unpacked = buffer.readUInt32LE(offset + 24);
    const local = buffer.readUInt32LE(offset + 42);
    if (
      flags & 1 ||
      unpacked > 16 * 1024 * 1024 ||
      total + unpacked > 32 * 1024 * 1024
    )
      throw new SheetError(
        "A planilha é grande demais depois de descompactada (limite de 32 MB) ou está protegida por senha. Remova a proteção, abas e imagens desnecessárias e envie novamente.",
      );
    if (buffer.readUInt32LE(local) !== 0x04034b50)
      throw new SheetError(
        "A planilha parece estar corrompida. Abra-a no Excel, salve novamente como .xlsx e reenvie.",
      );
    const start =
      local +
      30 +
      buffer.readUInt16LE(local + 26) +
      buffer.readUInt16LE(local + 28);
    if (start + packed > buffer.length)
      throw new SheetError(
        "O arquivo da planilha está incompleto (o envio ou o download pode ter sido interrompido). Salve-o novamente e reenvie.",
      );
    const data = buffer.subarray(start, start + packed);
    const size =
      method === 0
        ? data.length
        : method === 8
          ? inflateRawSync(data, { maxOutputLength: 16 * 1024 * 1024 }).length
          : -1;
    if (size !== unpacked)
      throw new SheetError(
        "A planilha parece estar corrompida. Abra-a no Excel, salve novamente como .xlsx e reenvie.",
      );
    total += size;
    offset +=
      46 +
      buffer.readUInt16LE(offset + 28) +
      buffer.readUInt16LE(offset + 30) +
      buffer.readUInt16LE(offset + 32);
  }
}
function text(cell?: XLSX.CellObject) {
  if (!cell || cell.v == null) return "";
  if (cell.t === "e")
    throw new SheetError(
      `a célula contém um erro do Excel (${String(cell.w ?? "#ERRO")}); corrija a fórmula ou digite o valor`,
    );
  if (cell.t === "n" && /^0+$/.test(String(cell.z ?? "")))
    return XLSX.SSF.format(cell.z!, cell.v);
  return String(cell.v).trim();
}
export function money(value: unknown): string {
  let s = String(value ?? "")
    .trim()
    .replace(/^R\$\s*/, "")
    .replace(/\s/g, "");
  if (s.includes(",")) {
    if (!/^(?:\d{1,3}(?:\.\d{3})*|\d+),\d{1,2}$/.test(s))
      throw new SheetError(
        `"${String(value)}" não é um valor em reais válido; use o formato 1.234,56`,
      );
    s = s.replaceAll(".", "").replace(",", ".");
  }
  if (!/^\d{1,13}(?:\.\d{1,2})?$/.test(s))
    throw new SheetError(
      `"${String(value ?? "")}" não é um valor válido; informe um número positivo com até duas casas decimais (ex.: 1500,00)`,
    );
  const [whole, cents = ""] = s.split(".");
  return `${BigInt(whole)}.${cents.padEnd(2, "0")}`;
}
export function plusOne(value: string) {
  const [whole, cents] = money(value).split(".");
  return money(`${BigInt(whole) + 1n}.${cents}`);
}
function date(cell: XLSX.CellObject | undefined, date1904: boolean) {
  if (cell?.t === "n") {
    const d = XLSX.SSF.parse_date_code(Number(cell.v), { date1904 });
    if (!d || d.y < 1900 || (d.y === 1900 && d.m === 2 && d.d === 29))
      throw new SheetError("a data não é válida; use o formato DD/MM/AAAA");
    return `${d.y.toString().padStart(4, "0")}-${d.m.toString().padStart(2, "0")}-${d.d.toString().padStart(2, "0")}`;
  }
  const s = text(cell),
    match = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(s);
  return match ? `${match[3]}-${match[2]}-${match[1]}` : s;
}
export function readSpreadsheet(buffer: Buffer) {
  try {
    if (buffer.length < 8)
      throw new SheetError(
        "O arquivo enviado está vazio ou não é uma planilha do Excel. Selecione um arquivo .xlsx ou .xls.",
      );
    checkWorkbookSize(buffer);
    const book = XLSX.read(buffer, {
      type: "buffer",
      cellNF: true,
      cellFormula: true,
      sheetRows: 10003,
    });
    if (book.SheetNames.length !== 1)
      throw new SheetError(
        `A planilha tem ${book.SheetNames.length} abas (${book.SheetNames.join(", ")}), mas o sistema só aceita uma única aba com os ativos. Remova as outras abas e envie novamente.`,
      );
    const sheet = book.Sheets[book.SheetNames[0]];
    if (!sheet?.["!ref"])
      throw new SheetError(
        "A aba da planilha está vazia. Confira se o arquivo certo foi selecionado.",
      );
    const range = XLSX.utils.decode_range(sheet["!fullref"] ?? sheet["!ref"]);
    if (range.e.r > 10001 || range.e.c > 31)
      throw new SheetError(
        `A planilha excede o limite de 10.000 ativos e 32 colunas (encontradas ${range.e.r} linhas e ${range.e.c + 1} colunas). Divida o arquivo em partes menores. Se as linhas parecem vazias, apague as linhas e colunas excedentes no Excel.`,
      );
    const columns = new Map<string, number>();
    for (let c = range.s.c; c <= range.e.c; c++) {
      const key = aliases.get(
        normalize(text(sheet[XLSX.utils.encode_cell({ r: range.s.r, c })])),
      );
      if (key) {
        if (columns.has(key))
          throw new SheetError(
            `A coluna "${columnName(key)}" aparece mais de uma vez no cabeçalho. Deixe apenas uma e envie novamente.`,
          );
        columns.set(key, c);
      }
    }
    const modern = columns.has("status");
    if (Object.values(legacy).some((k) => !columns.has(k)))
      throw new SheetError(
        `Faltam colunas obrigatórias na primeira linha da planilha: ${Object.values(
          legacy,
        )
          .filter((k) => !columns.has(k))
          .map(columnName)
          .join(
            ", ",
          )}. As colunas esperadas são: ${Object.keys(headers).join(", ")}.`,
      );
    const rows: {
      line: number;
      incoming: Record<string, string>;
      errors: string[];
    }[] = [];
    const seen = new Set<string>();
    for (let r = range.s.r + 1; r <= range.e.r; r++) {
      const cell = (key: string): XLSX.CellObject | undefined =>
        sheet[XLSX.utils.encode_cell({ r, c: columns.get(key)! })];
      if ([...columns.keys()].every((k) => cell(k)?.v == null)) continue;
      // Only the structurally empty footer is skipped; a legitimate asset named Total is not.
      if (
        r === range.e.r &&
        normalize(text(cell("patrimony"))) === "total" &&
        [
          "description",
          "group",
          "uniqueCode",
          "originUnit",
          "incorporationDate",
          "status",
        ].every((k) => !columns.has(k) || !text(cell(k)))
      )
        continue;
      const incoming: Record<string, string> = {},
        errors: string[] = [];
      for (const key of columns.keys()) {
        try {
          if (key === "incorporationDate")
            incoming[key] = date(cell(key), !!book.Workbook?.WBProps?.date1904);
          else if (key === "value") {
            if (cell(key)?.f && cell(key)?.v == null)
              throw new SheetError(
                "a célula tem uma fórmula sem resultado salvo; abra a planilha no Excel, recalcule e salve antes de enviar",
              );
            incoming[key] = money(cell(key)?.v);
          } else if (key === "patrimony" && cell(key)?.t === "n") {
            if (!Number.isSafeInteger(cell(key)?.v) || Number(cell(key)?.v) < 0)
              throw new SheetError(
                "o número é longo demais ou negativo para ser lido com segurança; formate a coluna como Texto no Excel",
              );
            incoming[key] = text(cell(key));
          } else incoming[key] = text(cell(key));
        } catch (e) {
          incoming[key] = "";
          errors.push(`${columnName(key)}: ${(e as Error).message}`);
        }
      }
      if (modern) {
        const original = incoming.status;
        const source = normalize(original);
        incoming.status =
          source === "incorporado" ? "I" : source === "baixado" ? "X" : "";
        if (!incoming.status)
          errors.push(
            `Status: "${original}" não é reconhecido; use Incorporado ou Baixado`,
          );
      }
      const valid = assetInput.safeParse(incoming);
      if (!valid.success)
        errors.push(
          ...valid.error.issues.map(
            (i) =>
              `${columnName(String(i.path[0] ?? ""))}: ${describeIssue(i)}`,
          ),
        );
      if (seen.has(incoming.patrimony))
        errors.push(
          `NroPatrimonio: o número ${incoming.patrimony} aparece em mais de uma linha; o sistema não sabe qual usar. Deixe apenas uma linha por patrimônio`,
        );
      seen.add(incoming.patrimony);
      // Old files preserve existing operational status; modern files are authoritative.
      rows.push({ line: r + 1, incoming, errors });
    }
    if (!rows.length)
      throw new SheetError(
        "Nenhum ativo foi encontrado abaixo do cabeçalho. Confira se os dados começam na segunda linha.",
      );
    if (rows.length > 10000)
      throw new SheetError(
        `A planilha tem ${rows.length} ativos e o limite é 10.000 por envio. Divida o arquivo em partes.`,
      );
    return rows;
  } catch (e) {
    throw new BadRequestException({
      message:
        e instanceof SheetError
          ? e.message
          : "Não foi possível ler a planilha. Abra-a no Excel, salve novamente como .xlsx e reenvie.",
      code: "SPREADSHEET_INVALID",
      technical: e instanceof Error ? `${e.name}: ${e.message}` : String(e),
    });
  }
}
