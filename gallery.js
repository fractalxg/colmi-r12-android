"use strict";
const shaPattern = /^[0-9a-f]{40}$/;
const $ = (id) => document.getElementById(id);
const view = {index: [], sha: null, manifest: null, orientation: "portrait", request: 0, expanded: new Set()};
const stateNames = {
  empty: "Vazio", success: "Com dados", light: "Tema claro", dark: "Tema escuro", charging: "Carregando",
  searching: "Buscando", found: "Dispositivo encontrado", "not-found": "Nenhum dispositivo", "scan-error": "Erro de busca",
  "connection-error": "Erro de conexão", background: "Segundo plano", syncing: "Sincronizando",
  unpaired: "Sem pareamento", update: "Atualização disponível", measuring: "Medição em andamento",
  live: "Leitura ao vivo", calibrating: "Calibração", recognized: "Gesto reconhecido", touch: "Toque detectado",
  prompt: "Permissão solicitada"
};

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text) element.textContent = text;
  if (className) element.className = className;
  return element;
}


async function read(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(String(response.status));
  return response.json();
}

function status(message) {
  $("status").replaceChildren(document.createTextNode(message));
  const repository = view.manifest?.repo;
  if (view.sha && typeof repository === "string" && /^[\w.-]+\/[\w.-]+$/.test(repository)) {
    const link = node("a", " Ver commit");
    link.href = `https://github.com/${repository}/commit/${view.sha}`;
    $("status").append(link);
  }
}

function share() {
  const url = new URL(location.href);
  url.searchParams.set("commit", view.sha);
  url.searchParams.set("orientation", view.orientation);
  url.searchParams.delete("file");
  if (url.href !== location.href) history.pushState({}, "", url);
}

function render() {
  $("screens").replaceChildren();
  if (!view.manifest) return;
  const manifest = view.manifest;
  const captures = manifest.captures.filter((entry) => (entry.orientation || "portrait") === view.orientation);
  if (!captures.length) {
    $("screens").append(node("p", "Este commit ainda não tem capturas nesta orientação.", "empty"));
    return;
  }
  for (const screen of manifest.inventory.screens) {
    const entries = captures.filter((capture) => capture.screen === screen.id);
    if (!entries.length) continue;
    const group = node("details", "", "screen");
    group.open = view.expanded.has(screen.id);
    group.ontoggle = () => { if (group.open) view.expanded.add(screen.id); else view.expanded.delete(screen.id); };
    group.append(node("summary", `${screen.title} · ${entries.length}`), node("p", screen.flow, "screen-flow"));
    const list = node("div", "", "capture-list " + view.orientation);
    for (const entry of entries) {
      const label = stateNames[entry.scenario] || entry.scenario;
      const title = `${screen.title} · ${label}`;
      const image = node("img");
      image.src = `./commits/${manifest.sha}/${entry.image}`;
      image.alt = title;
      image.loading = "lazy";
      const button = node("button", "", "capture");
      button.type = "button";
      button.append(image, node("span", label));
      button.onclick = () => {
        const large = $("large-shot").querySelector("img");
        large.src = image.src;
        large.alt = title;
        $("image-title").textContent = title;
        $("large-shot").showModal();
      };
      list.append(button);
    }
    group.append(list);
    $("screens").append(group);
  }
}

function orientation(value) {
  view.orientation = value === "landscape" ? "landscape" : "portrait";
  $("orientation").querySelector(`[value="${view.orientation}"]`).checked = true;
}

async function openCommit(sha, updateUrl = true) {
  if (!shaPattern.test(sha)) return;
  if ($("large-shot").open) $("large-shot").close();
  const request = ++view.request;
  view.sha = sha;
  view.manifest = null;
  $("sha").value = sha;
  $("commits").value = view.index.some((entry) => entry.sha === sha) ? sha : "";
  render();
  status("Carregando…");
  if (updateUrl) share();
  try {
    const manifest = await read(`./commits/${sha}/manifest.json`);
    if (request !== view.request) return;
    if (manifest.sha !== sha) throw new Error("SHA divergente");
    view.manifest = manifest;
    if (!view.expanded.size && manifest.inventory.screens.length) view.expanded.add(manifest.inventory.screens[0].id);
    render();
    status(`${manifest.inventory.screens.length} telas · ${sha.slice(0, 12)} · ${manifest.subject}.`);
  } catch (error) {
    if (request === view.request) status(error.message === "404" ? "Este commit ainda não tem capturas publicadas." : "Não foi possível carregar as capturas.");
  }
}

async function start() {
  try {
    view.index = (await read("./index.json")).filter((entry) => shaPattern.test(entry.sha));
    for (const entry of view.index) {
      const option = node("option", `${entry.sha.slice(0, 12)} · ${entry.subject}`);
      option.value = entry.sha;
      $("commits").append(option);
    }
  } catch { status("O índice da galeria está indisponível."); }
  function fromUrl() {
    const params = new URLSearchParams(location.search);
    orientation(params.get("orientation"));
    const sha = params.get("commit")?.toLowerCase() || view.index[0]?.sha;
    if (sha && shaPattern.test(sha)) openCommit(sha, false);
    else if (sha) status("Informe um SHA completo de 40 caracteres.");
    else if (view.index.length === 0) status("Ainda não há capturas publicadas.");
  }
  $("commit-form").onsubmit = (event) => {
    event.preventDefault();
    openCommit($("sha").value.trim().toLowerCase());
  };
  $("commits").onchange = () => openCommit($("commits").value);
  $("orientation").onchange = (event) => {
    orientation(event.target.value);
    if (view.sha) share();
    render();
  };
  window.addEventListener("popstate", fromUrl);
  fromUrl();
}
start();
