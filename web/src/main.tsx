import React from "react";
import { createRoot } from "react-dom/client";
import * as A from "./api";
import { usePatrimonio } from "./app-state";
import { sections, Section } from "./navigation";
import "./style.css";
import { Dashboard } from "./features/Dashboard";
import { Assets } from "./features/Assets";
import { AssetDetail } from "./features/AssetDetail";
import { Imports } from "./features/Imports";
import { Inventories } from "./features/Inventories";
import { Divergences } from "./features/Divergences";
import { Locations } from "./features/Locations";
import { Units } from "./features/Units";
import { Users } from "./features/Users";
import { Settings } from "./features/Settings";
import { Reports } from "./features/Reports";
import { Audit } from "./features/Audit";
import { Help } from "./features/Help";
import { ErrorNotice } from "./components/ErrorNotice";
function App() {
  const state = usePatrimonio();
  const {
    token,
    setToken,
    user,
    setUser,
    section,
    setSection,
    error,
    setError,
    notice,
    setNotice,
    busy,
    setBusy,
    revision,
    setRevision,
    assets,
    setAssets,
    locations,
    setLocations,
    units,
    setUnits,
    detail,
    setDetail,
    dashboard,
    setDashboard,
    inventories,
    setInventories,
    inventory,
    setInventory,
    divergences,
    setDivergences,
    users,
    setUsers,
    settings,
    setSettings,
    audit,
    setAudit,
    batch,
    setBatch,
    decisions,
    setDecisions,
    filter,
    setFilter,
    admin,
    operator,
    canAccessSection,
    run,
    refreshDetail,
    form,
    choose,
  } = state;
  if (!token || !user)
    return (
      <main className="login">
        <div className="login-brand">
          <img
            className="brand-icon"
            src="/patrimonio-fatec.svg"
            alt="Patrimônio Fatec"
            width="42"
            height="42"
          />
          <p>FATEC · GESTÃO PATRIMONIAL</p>
          <h1>
            Cada ativo.
            <br />
            Uma história registrada.
          </h1>
          <p>Inventário, movimentação e controle do patrimônio da unidade.</p>
        </div>
        <form
          className="login-card"
          onSubmit={(e) => {
            const b = form(e);
            void run(async () => {
              const result = await A.request<{ token: string; user: A.User }>(
                "auth/login",
                "",
                b,
              );
              sessionStorage.setItem("token", result.token);
              setToken(result.token);
              setUser(result.user);
            }, "");
          }}
        >
          <h2>Acessar o sistema</h2>
          <label>
            E-mail
            <input type="email" name="email" autoComplete="username" required />
          </label>
          <label>
            Senha
            <input
              type="password"
              name="password"
              autoComplete="current-password"
              required
            />
          </label>
          <button disabled={busy}>Entrar</button>
          <ErrorNotice error={error} />
          {token && (
            <button
              type="button"
              className="secondary"
              onClick={() => {
                sessionStorage.removeItem("token");
                setToken("");
              }}
            >
              Voltar ao login
            </button>
          )}
        </form>
      </main>
    );
  return (
    <div className="layout">
      <aside>
        <div className="brand">
          <img
            className="brand-icon"
            src="/patrimonio-fatec.svg"
            alt="Patrimônio Fatec"
            width="42"
            height="42"
          />
          <div>
            Patrimônio<small>FATEC · UNIDADE DE ENSINO</small>
          </div>
        </div>
        <nav>
          {(Object.keys(sections) as Section[])
            .filter(canAccessSection)
            .map((s) => (
              <button
                key={s}
                aria-current={section === s ? "page" : undefined}
                className={section === s ? "selected" : ""}
                onClick={() => choose(s)}
              >
                {sections[s]}
              </button>
            ))}
        </nav>
        <div className="account">
          <strong>{user.name}</strong>
          <small>{user.role}</small>
          <button
            onClick={async () => {
              try {
                await A.request("auth/logout", token, {});
              } catch (error) {
                if (!(error instanceof A.ApiError && error.status === 401)) {
                  setError(
                    new A.ApiError(
                      "Não foi possível encerrar a sessão no servidor, então você continua conectado. Verifique a conexão com a rede e clique em Sair novamente.",
                      error instanceof A.ApiError ? error.status : 0,
                      error instanceof A.ApiError
                        ? error.details
                        : { technicalMessage: String(error) },
                      error instanceof A.ApiError ? error.code : "",
                      error instanceof A.ApiError ? error.requestId : "",
                    ),
                  );
                  return;
                }
              }
              sessionStorage.removeItem("token");
              setToken("");
              setUser(null);
              setAssets([]);
              setLocations([]);
              setUnits([]);
              setDetail(null);
              setInventories([]);
              setInventory(null);
              setDivergences([]);
              setUsers([]);
              setAudit([]);
              setBatch(null);
              setSettings([]);
            }}
          >
            Sair
          </button>
        </div>
      </aside>
      <main>
        <header>
          <div>
            <p className="eyebrow">GESTÃO PATRIMONIAL</p>
            <h1>{sections[section]}</h1>
          </div>
          <span className="unit-label">Unidade de ensino</span>
        </header>
        <ErrorNotice error={error} />
        {notice && (
          <div role="status" className="notice">
            {notice}
          </div>
        )}
        <Dashboard state={state} />
        <Assets state={state} />
        <AssetDetail state={state} />
        <Imports state={state} />
        <Inventories state={state} />
        <Divergences state={state} />
        <Locations state={state} />
        <Units state={state} />
        <Users state={state} />
        <Settings state={state} />
        <Reports state={state} />
        <Audit state={state} />
        <Help state={state} />
        <footer>
          Gestão patrimonial · Histórico preservado · Uso interno da unidade
        </footer>
      </main>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
