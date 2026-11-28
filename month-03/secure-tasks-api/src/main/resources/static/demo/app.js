"use strict";

// The access token lives only in this variable. It is never written to a cookie,
// localStorage, sessionStorage or any other persistent store, and it survives only
// for as long as this page stays open. Reloading the page logs the user out.
let accessToken = null;
let currentUser = null;

const authSection = document.getElementById("auth-section");
const sessionSection = document.getElementById("session-section");

const registerForm = document.getElementById("register-form");
const registerResult = document.getElementById("register-result");
const loginForm = document.getElementById("login-form");
const loginResult = document.getElementById("login-result");

const currentUsername = document.getElementById("current-username");
const currentRole = document.getElementById("current-role");
const currentId = document.getElementById("current-id");
const tokenPreview = document.getElementById("token-preview");
const sessionResult = document.getElementById("session-result");
const refreshMeButton = document.getElementById("refresh-me-button");
const logoutButton = document.getElementById("logout-button");

const createTaskForm = document.getElementById("create-task-form");
const createTaskResult = document.getElementById("create-task-result");
const taskList = document.getElementById("task-list");
const taskListResult = document.getElementById("task-list-result");
const refreshTasksButton = document.getElementById("refresh-tasks-button");

/** Clears a result container and writes a single line of plain text into it. */
function showMessage(container, text, isError) {
  container.textContent = "";
  const line = document.createElement("p");
  line.textContent = text;
  line.className = isError ? "error" : "success";
  container.appendChild(line);
}

/**
 * Renders a Spring ProblemDetail body (from ApiExceptionHandler) as plain text.
 * Only textContent is used, so a malicious task title or error message in the
 * response body can never be interpreted as markup.
 */
function describeProblem(status, problem) {
  if (!problem || typeof problem !== "object") {
    return `Request failed with status ${status}.`;
  }
  let text = problem.detail || problem.title || `Request failed with status ${status}.`;
  if (problem.errors && typeof problem.errors === "object") {
    const fieldMessages = Object.entries(problem.errors)
        .map(([field, messages]) => `${field}: ${Array.isArray(messages) ? messages.join(", ") : messages}`);
    if (fieldMessages.length > 0) {
      text += " (" + fieldMessages.join("; ") + ")";
    }
  }
  return text;
}

/**
 * Calls a same-origin API endpoint, attaching the bearer token explicitly.
 * On a 401 from a request that carried a token, the token is treated as no longer
 * usable: it is cleared and the interface returns to the logged-out state, matching
 * how the server treats an expired, tampered or revoked-by-deletion access token.
 */
async function apiFetch(path, options = {}) {
  const headers = new Headers(options.headers || {});
  const hadToken = Boolean(accessToken);
  if (accessToken) {
    headers.set("Authorization", `Bearer ${accessToken}`);
  }
  const response = await fetch(path, { ...options, headers });
  if (response.status === 401 && hadToken) {
    endSession();
    showMessage(sessionResult, "Your session expired or is no longer valid. Please log in again.", true);
  }
  return response;
}

async function parseJsonSafely(response) {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

function showLoggedOutView() {
  authSection.hidden = false;
  sessionSection.hidden = true;
}

function showLoggedInView() {
  authSection.hidden = true;
  sessionSection.hidden = false;
}

function endSession() {
  accessToken = null;
  currentUser = null;
  taskList.textContent = "";
  showLoggedOutView();
}

function renderTasks(tasks) {
  taskList.textContent = "";
  for (const task of tasks) {
    const item = document.createElement("li");

    const title = document.createElement("span");
    title.className = "task-title";
    title.textContent = `#${task.id} ${task.title}`;

    const deleteButton = document.createElement("button");
    deleteButton.type = "button";
    deleteButton.textContent = "Delete";
    deleteButton.addEventListener("click", () => deleteTask(task.id));

    item.appendChild(title);
    item.appendChild(deleteButton);
    taskList.appendChild(item);
  }
}

async function loadTasks() {
  const response = await apiFetch("/tasks");
  if (!response.ok) {
    const problem = await parseJsonSafely(response);
    showMessage(taskListResult, describeProblem(response.status, problem), true);
    return;
  }
  const tasks = await response.json();
  renderTasks(tasks);
  showMessage(taskListResult, `Loaded ${tasks.length} task(s).`, false);
}

async function loadCurrentUser(usernameForDisplay) {
  const response = await apiFetch("/users/me");
  if (!response.ok) {
    const problem = await parseJsonSafely(response);
    showMessage(sessionResult, describeProblem(response.status, problem), true);
    return false;
  }
  currentUser = await response.json();
  currentUsername.textContent = usernameForDisplay || "(unknown)";
  currentId.textContent = String(currentUser.id);
  currentRole.textContent = currentUser.role;
  tokenPreview.textContent = accessToken ? accessToken.slice(0, 12) + "..." : "-";
  return true;
}

registerForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const username = document.getElementById("register-username").value;
  const password = document.getElementById("register-password").value;

  const response = await apiFetch("/auth/register", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username, password })
  });

  if (!response.ok) {
    const problem = await parseJsonSafely(response);
    showMessage(registerResult, describeProblem(response.status, problem), true);
    return;
  }

  const created = await response.json();
  showMessage(registerResult, `Registered "${created.username}" (id ${created.id}, role ${created.role}). You can log in now.`, false);
  registerForm.reset();
});

loginForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const username = document.getElementById("login-username").value;
  const password = document.getElementById("login-password").value;

  const response = await apiFetch("/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username, password })
  });

  if (!response.ok) {
    const problem = await parseJsonSafely(response);
    showMessage(loginResult, describeProblem(response.status, problem), true);
    return;
  }

  const tokenResponse = await response.json();
  accessToken = tokenResponse.accessToken;
  loginForm.reset();
  showMessage(loginResult, "", false);

  const loaded = await loadCurrentUser(username);
  if (loaded) {
    showLoggedInView();
    sessionResult.textContent = "";
    await loadTasks();
  }
});

refreshMeButton.addEventListener("click", () => loadCurrentUser(currentUsername.textContent));

logoutButton.addEventListener("click", () => {
  // Client-side logout only: there is no server-side session to end, so this just
  // discards the in-memory token. The next protected request would be unauthenticated.
  endSession();
  showMessage(loginResult, "Logged out.", false);
});

createTaskForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const titleInput = document.getElementById("task-title");
  const title = titleInput.value;

  const response = await apiFetch("/tasks", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ title })
  });

  if (!response.ok) {
    const problem = await parseJsonSafely(response);
    showMessage(createTaskResult, describeProblem(response.status, problem), true);
    return;
  }

  const created = await response.json();
  showMessage(createTaskResult, `Created task #${created.id}.`, false);
  titleInput.value = "";
  await loadTasks();
});

refreshTasksButton.addEventListener("click", () => loadTasks());

async function deleteTask(id) {
  const response = await apiFetch(`/tasks/${id}`, { method: "DELETE" });
  if (!response.ok && response.status !== 204) {
    const problem = await parseJsonSafely(response);
    showMessage(taskListResult, describeProblem(response.status, problem), true);
    return;
  }
  await loadTasks();
}

showLoggedOutView();
