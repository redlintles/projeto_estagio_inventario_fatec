import { ConflictException, BadRequestException } from "@nestjs/common";
import { Asset, AssetStatus } from "./model";
const statusNames: Record<string, string> = {
  I: "Incorporado",
  A: "Ativo",
  D: "Disponibilizado",
  B: "A baixar",
  T: "Transferido",
  X: "Baixado",
};
export function checkVersion(asset: Asset, expected: number) {
  if (asset.version !== expected)
    throw new ConflictException({
      message:
        "Este ativo foi alterado por outra pessoa (ou em outra aba) depois que você abriu a tela. Nada foi salvo; revise os dados atuais e repita a operação.",
      current: asset,
    });
}
export function requireStatus(asset: Asset, allowed: AssetStatus[]) {
  if (!allowed.includes(asset.status))
    throw new ConflictException(
      `Esta operação não é permitida para um ativo com status "${statusNames[asset.status] ?? asset.status}". Ela só vale para: ${allowed.map((s) => statusNames[s] ?? s).join(", ")}.`,
    );
}
export function conditionValue(value: number) {
  if (!Number.isInteger(value) || value < 1 || value > 5)
    throw new BadRequestException(
      "A condição do bem deve ser uma nota inteira de 1 (péssima) a 5 (ótima).",
    );
  return value;
}
export function isOverdue(
  availableAt: Date | null,
  days: number,
  now = new Date(),
) {
  return (
    availableAt !== null &&
    now.getTime() - availableAt.getTime() > days * 86400000
  );
}
export const officialFields = [
  "patrimony",
  "description",
  "group",
  "uniqueCode",
  "originUnit",
  "incorporationDate",
  "value",
  "status",
] as const;
export function compareFields(
  current: Record<string, string>,
  incoming: Record<string, string>,
) {
  return officialFields.filter((key) => current[key] !== incoming[key]);
}
