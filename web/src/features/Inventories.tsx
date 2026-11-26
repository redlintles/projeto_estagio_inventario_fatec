import React from "react";
import * as A from "../api";
import { AppState } from "../app-state";
export function Inventories({ state }: { state: AppState }) {
  const {
    token,
    section,
    busy,
    assets,
    locations,
    inventories,
    inventory,
    setInventory,
    filter,
    can,
    run,
    form,
  } = state;
  const operator = can("inventories.manage");
  return (
    <>
      {section === "inventories" && (
        <>
          <div className="panel">
            <h2>Conferência por localização</h2>
            <p>
              Prepare os inventários antes de ir a uma sala sem internet. O
              aplicativo mantém as leituras no aparelho até a sincronização.
            </p>
            {operator && (
              <form
                className="inline-form"
                onSubmit={(e) => {
                  const b = form(e);
                  void run(async () =>
                    setInventory(
                      await A.request<A.Inventory>("inventories", token, b),
                    ),
                  );
                }}
              >
                <select name="locationId" required>
                  <option value="">Selecione uma localização</option>
                  {locations
                    .filter((l) => l.active)
                    .map((l) => (
                      <option key={l.id} value={l.id}>
                        {A.locationLabel(l)}
                      </option>
                    ))}
                </select>
                <button disabled={busy}>Iniciar inventário</button>
              </form>
            )}
          </div>
          {inventories.map((i) => (
            <button
              className="inventory-row"
              key={i.id}
              onClick={() =>
                void run(
                  async () =>
                    setInventory(
                      await A.request<A.Inventory>(
                        `inventories/${i.id}`,
                        token,
                      ),
                    ),
                  "",
                )
              }
            >
              <strong>
                {locations.find((l) => l.id === i.locationId)?.description}
              </strong>
              <span>
                {new Date(i.startedAt).toLocaleString("pt-BR")} ·{" "}
                {i.status === "OPEN"
                  ? "Aberto"
                  : i.status === "CANCELLED"
                    ? "Cancelado"
                    : "Encerrado"}
              </span>
            </button>
          ))}
          {inventory && (
            <div className="panel">
              <h2>Inventário {inventory.id.slice(0, 8)}</h2>
              <p>
                {inventory.items?.filter((i) => i.result !== "NOT_FOUND")
                  .length ?? 0}{" "}
                conferidos · {inventory.notFoundIds?.length ?? 0} não
                encontrados · {inventory.missingIds?.length ?? 0} esperados
                ainda não conferidos
              </p>
              {inventory.expectedAssets && (
                <ul>
                  {inventory.expectedAssets
                    .filter(
                      (a) =>
                        inventory.missingIds?.includes(a.id) ||
                        inventory.notFoundIds?.includes(a.id),
                    )
                    .map((a) => (
                      <li key={a.id}>
                        {a.patrimony} · {a.description} —{" "}
                        {inventory.notFoundIds?.includes(a.id)
                          ? "Não encontrado"
                          : "A conferir"}
                      </li>
                    ))}
                </ul>
              )}
              {inventory.status === "OPEN" &&
                operator &&
                (inventory.userId === state.user?.id ||
                  state.user?.role === "ADMIN") && (
                  <>
                    <form
                      className="grid-form"
                      onSubmit={(e) => {
                        const b = form(e);
                        void run(async () => {
                          const candidates = await A.request<A.Asset[]>(
                            `assets?patrimony=${encodeURIComponent(b.patrimony)}`,
                            token,
                          );
                          const asset = candidates.find(
                            (a) => a.patrimony === b.patrimony,
                          );
                          if (!asset)
                            throw new Error(
                              `Nenhum ativo com o patrimônio "${b.patrimony}" foi encontrado no cadastro. Confira o número na etiqueta ou registre uma divergência de etiqueta.`,
                            );
                          await A.request(
                            `inventories/${inventory.id}/scans`,
                            token,
                            {
                              assetId: asset.id,
                              expectedVersion: asset.version,
                              observedAt: new Date().toISOString(),
                              ...(b.type
                                ? {
                                    divergence: {
                                      type: b.type,
                                      foundDescription: b.foundDescription,
                                      notes: b.notes,
                                    },
                                  }
                                : {}),
                            },
                          );
                          setInventory(
                            await A.request<A.Inventory>(
                              `inventories/${inventory.id}`,
                              token,
                            ),
                          );
                        });
                      }}
                    >
                      <label>
                        Patrimônio
                        <input name="patrimony" required />
                      </label>
                      <label>
                        Divergência
                        <select name="type">
                          <option value="">Conferência correta</option>
                          <option value="WRONG_LOCATION">
                            Localização incorreta
                          </option>
                          <option value="WRONG_LABEL">
                            Etiqueta incorreta
                          </option>
                          <option value="WRONG_ITEM">Bem diferente</option>
                          <option value="DUPLICATE">
                            Patrimônio duplicado
                          </option>
                          <option value="OTHER">Outra</option>
                        </select>
                      </label>
                      <label>
                        Descrição encontrada
                        <input name="foundDescription" />
                      </label>
                      <label>
                        Observação
                        <input name="notes" />
                      </label>
                      <button disabled={busy}>Registrar conferência</button>
                    </form>
                    <button
                      className="secondary"
                      disabled={busy}
                      onClick={() =>
                        void run(async () => {
                          // POST explícito: sem corpo, request() faria um GET.
                          await A.request(
                            `inventories/${inventory.id}/close`,
                            token,
                            {},
                            "POST",
                          );
                          // A resposta do close não traz itens; recarrega o detalhe completo.
                          setInventory(
                            await A.request<A.Inventory>(
                              `inventories/${inventory.id}`,
                              token,
                            ),
                          );
                        }, "Inventário encerrado. Leituras pendentes no celular não serão aceitas.")
                      }
                    >
                      Encerrar inventário
                    </button>
                  </>
                )}
            </div>
          )}
        </>
      )}
    </>
  );
}
