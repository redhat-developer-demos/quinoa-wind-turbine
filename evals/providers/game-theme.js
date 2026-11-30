// The promptfoo provider for the game's AI theme endpoints. promptfoo renders the prompt and
// calls callApi here; this logs in through the dashboard's form auth like ThemeAiTest does and
// posts to /api/theme/generate or /api/theme/suggest-names, picked by the endpoint var.
//
// The output is a JSON wrapper {status, body}: an assertion needs the HTTP status to tell a
// rejected theme from a model that answered nothing.

const GAME = process.env.GAME_URL || 'http://localhost:8080';
const USERNAME = process.env.GAME_ADMIN_USERNAME || 'developer';
const PASSWORD = process.env.GAME_ADMIN_PASSWORD || 'developer';

async function login() {
  let response;
  try {
    response = await fetch(`${GAME}/j_security_check`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ j_username: USERNAME, j_password: PASSWORD }),
      redirect: 'manual',
    });
  } catch (e) {
    throw new Error(
      `Cannot reach the game at ${GAME}. Start it with GAME_AI_ENABLED=true ./mvnw quarkus:dev`,
    );
  }
  const cookies = response.headers.getSetCookie ? response.headers.getSetCookie() : [];
  const credential = cookies
    .map((cookie) => cookie.split(';')[0])
    .find((cookie) => cookie.startsWith('quarkus-credential='));
  if (!credential) {
    throw new Error(
      `Login as ${USERNAME} failed (HTTP ${response.status}). Check GAME_ADMIN_USERNAME and GAME_ADMIN_PASSWORD.`,
    );
  }
  return credential;
}

class GameThemeProvider {
  id() {
    return 'game-theme';
  }

  async callApi(prompt, context) {
    const endpoint = context?.vars?.endpoint === 'suggest-names' ? 'suggest-names' : 'generate';
    const cookie = await login();
    const response = await fetch(`${GAME}/api/theme/${endpoint}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Cookie: cookie },
      body: JSON.stringify({ prompt }),
    });
    let body;
    try {
      body = await response.json();
    } catch (e) {
      body = { errors: [`Response was not JSON: ${await response.text()}`] };
    }
    return { output: JSON.stringify({ status: response.status, body }) };
  }
}

module.exports = GameThemeProvider;
