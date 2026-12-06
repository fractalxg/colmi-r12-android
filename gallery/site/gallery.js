"use strict";
const repo = "fractalxg/colmi-r12-android";
const commitPattern = /^[0-9a-f]{40}$/;
const $ = (id) => document.getElementById(id);
const app = {index: [], manifest: null, file: null, sha: null, request: 0};
const stateNames = {
  empty: "Vazio", success: "Com dados", light: "Lavanda", dark: "Ameixa escura", charging: "Carregando",
  searching: "Buscando", found: "Anel encontrado", "not-found": "Nenhum anel", "scan-error": "Erro de busca",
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
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return response.json();
}

function setStatus(message, sha) {
  $("status").replaceChildren(document.createTextNode(message));
  if (sha) {
    const commit = node("a", " Ver commit no GitHub");
    commit.href = `https://github.com/${repo}/commit/${sha}`;
    $("status").append(commit);
  }
}

function updateUrl() {
  const url = new URL(location.href);
  if (app.sha) url.searchParams.set("commit", app.sha);
  if (app.file) url.searchParams.set("file", app.file); else url.searchParams.delete("file");
  if (url.href !== location.href) history.pushState({}, "", url);
}

function showTree(files) {
  const root = {folders: new Map(), files: new Map()};
  for (const path of files) {
    const pieces = path.split("/");
    const name = pieces.pop();
    let branch = root;
    for (const part of pieces) {
      if (!branch.folders.has(part)) branch.folders.set(part, {folders: new Map(), files: new Map()});
      branch = branch.folders.get(part);
    }
    branch.files.set(name, path);
  }
  function render(branch, container, prefix = "") {
    for (const [name, subtree] of [...branch.folders].sort(([a], [b]) => a.localeCompare(b))) {
      const full = prefix + name + "/";
      const folder = node("details");
      folder.open = app.file?.startsWith(full) ?? false;
      folder.append(node("summary", name + "/"));
      const body = node("div", "", "tree-level");
      render(subtree, body, full);
      folder.append(body);
      container.append(folder);
    }
    for (const [name, path] of [...branch.files].sort(([a], [b]) => a.localeCompare(b))) {
      const file = node("button", name, "file");
      file.type = "button";
      file.title = path;
      file.dataset.file = path;
      file.setAttribute("aria-pressed", String(path === app.file));
      file.onclick = () => selectFile(path);
      container.append(file);
    }
  }
  $("tree").replaceChildren();
  render(root, $("tree"));
}

function selectFile(path) {
  app.file = path;
  for (const button of $("tree").querySelectorAll("button")) {
    button.setAttribute("aria-pressed", String(button.dataset.file === path));
  }
  updateUrl();
  showCaptures();
}

function showCaptures() {
  $("screens").replaceChildren();
  $("filter").replaceChildren();
  if (app.file) {
    $("filter").append(document.createTextNode(app.file + " "));
    const source = node("a", "Abrir fonte");
    source.href = `https://github.com/${repo}/blob/${app.sha}/${app.file.split("/").map(encodeURIComponent).join("/")}`;
    $("filter").append(source);
  }
  const manifest = app.manifest;
  if (!manifest) return;
  const matches = manifest.inventory.screens.filter((screen) => !app.file || screen.sources.includes(app.file));
  for (const screen of matches) {
    const block = node("article", "", "screen");
    block.append(node("h3", screen.title), node("p", screen.flow));
    const list = node("div", "", "capture-list");
    for (const scenario of screen.scenarios) {
      const capture = manifest.captures.find((entry) => entry.screen === screen.id && entry.scenario === scenario.id);
      const label = stateNames[scenario.id] || scenario.id;
      if (!capture) {
        list.append(node("p", `${label} · captura pendente`));
        continue;
      }
      const image = node("img");
      image.src = `./commits/${manifest.sha}/${capture.image}`;
      image.alt = `${screen.title} · ${label}`;
      image.loading = "lazy";
      const button = node("button", "", "capture");
      button.type = "button";
      button.append(image, node("span", label));
      button.onclick = () => {
        const large = $("large-shot").querySelector("img");
        large.src = image.src;
        large.alt = image.alt;
        $("large-shot").showModal();
      };
      list.append(button);
    }
    block.append(list);
    $("screens").append(block);
  }
  if (!matches.length) $("screens").append(node("p", "Este arquivo não está associado a telas neste commit."));
}

async function openCommit(sha, file = null, changeUrl = true) {
  if (!commitPattern.test(sha)) return;
  if ($("large-shot").open) $("large-shot").close();
  const request = ++app.request;
  app.sha = sha;
  app.file = file;
  app.manifest = null;
  $("sha").value = sha;
  $("commits").value = app.index.some((item) => item.sha === sha) ? sha : "";
  $("tree").replaceChildren();
  showCaptures();
  setStatus("Carregando…");
  if (changeUrl) updateUrl();
  try {
    const manifest = await read(`./commits/${sha}/manifest.json`);
    if (request !== app.request) return;
    if (manifest.sha !== sha) throw new Error("SHA divergente");
    app.manifest = manifest;
    if (!manifest.files.includes(app.file)) app.file = null;
    showTree(manifest.files);
    showCaptures();
    setStatus(`${manifest.captures.length} capturas · ${manifest.subject} · ${sha.slice(0, 12)}.`, sha);
  } catch (error) {
    if (request !== app.request) return;
    setStatus(error.message === "HTTP 404" ? "Este commit ainda não tem capturas publicadas." : "Não foi possível abrir o manifesto deste commit.", sha);
    try {
      const result = await read(`https://api.github.com/repos/${repo}/git/trees/${sha}?recursive=1`);
      if (request !== app.request || !Array.isArray(result.tree)) return;
      const files = result.tree.filter((entry) => entry.type !== "tree").map((entry) => entry.path);
      if (!files.includes(app.file)) app.file = null;
      showTree(files);
      showCaptures();
    } catch {
      if (request === app.request) $("tree").append(node("p", "Árvore indisponível. Consulte o commit no GitHub."));
    }
  }
}

async function start() {
  try {
    app.index = (await read("./index.json")).filter((item) => commitPattern.test(item.sha));
    for (const item of app.index) {
      const option = node("option", `${item.sha.slice(0, 12)} · ${item.subject}`);
      option.value = item.sha;
      $("commits").append(option);
    }
  } catch { setStatus("Índice indisponível."); }
  function fromUrl() {
    const url = new URL(location.href);
    const sha = url.searchParams.get("commit")?.toLowerCase() || app.index[0]?.sha;
    if (sha && commitPattern.test(sha)) openCommit(sha, url.searchParams.get("file"), false);
    else setStatus(sha ? "Informe um SHA completo de 40 caracteres." : "Ainda não há capturas publicadas.");
  }
  $("commit-form").onsubmit = (event) => {
    event.preventDefault();
    openCommit($("sha").value.trim().toLowerCase());
  };
  $("commits").onchange = () => openCommit($("commits").value);
  $("all-files").onclick = () => selectFile(null);
  window.addEventListener("popstate", fromUrl);
  fromUrl();
}
start();
