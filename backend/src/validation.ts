import { BadRequestException } from "@nestjs/common";
import { z } from "zod";
import { describeValidation } from "./error-text";
export function parse<T>(schema: z.ZodType<T>, body: unknown): T {
  // reportInput só é usado para saber se o campo veio vazio; o valor recebido
  // nunca volta na resposta (pode conter senha ou dados pessoais).
  const result = schema.safeParse(body, { reportInput: true });
  if (!result.success) {
    const { message, fields } = describeValidation(result.error.issues);
    throw new BadRequestException({
      message,
      code: "VALIDATION_FAILED",
      fields: fields.map(({ field, label, problem }) => ({
        field,
        label,
        problem,
      })),
      technical: fields.map((f) => `${f.field}: ${f.code}`).join("; "),
    });
  }
  return result.data;
}
export const uuid = z.uuid();
/** E-mail digitado: ignora espaços nas pontas (teclados móveis costumam acrescentá-los). */
export const emailInput = z.string().trim().pipe(z.email().max(254));
export const version = z.number().int().positive();
export const condition = z.number().int().min(1).max(5);
export const note = z.string().max(2000).default("");
export const assetInput = z
  .object({
    patrimony: z.string().trim().min(1).max(20),
    description: z.string().trim().min(1).max(255),
    group: z.string().trim().min(1).max(100),
    uniqueCode: z.string().trim().min(1).max(50),
    unitId: uuid.optional(),
    originUnit: z.string().trim().min(1).max(20),
    incorporationDate: z.iso.date(),
    status: z.enum(["I", "A", "X"]).default("I"),
    value: z.string().regex(/^\d{1,13}(\.\d{1,2})?$/),
  })
  .strict();
export const scanInput = z
  .object({
    assetId: uuid,
    expectedVersion: version,
    observedAt: z.iso.datetime({ offset: true }),
    condition: condition.optional(),
    divergence: z
      .object({
        type: z.enum([
          "WRONG_LABEL",
          "WRONG_ITEM",
          "DUPLICATE",
          "WRONG_LOCATION",
          "OTHER",
        ]),
        foundDescription: z.string().min(1).max(255),
        notes: note,
      })
      .optional(),
  })
  .strict();

export const missingInput = z
  .object({
    assetId: uuid,
    observedAt: z.iso.datetime({ offset: true }),
    notFound: z.literal(true),
  })
  .strict();
export const inventoryObservation = z.union([scanInput, missingInput]);
