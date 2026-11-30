# Evals

promptfoo evals for the race AI. The first pass covers the two theme paths, which are the AI
features with a REST surface: `POST /api/theme/generate` and `POST /api/theme/suggest-names`.

The evals run against a live dev-mode game, so they exercise the same system message, model
configuration and `ThemeValidator` rules the board uses. They are not part of the Maven build and
nothing in CI runs them.

## Running

Start the game. AI is on in dev by default; `GAME_AI_ENABLED=true` turns it on outside dev. The
theme model reads `OPENAI_API_KEY`, `OPENAI_BASE_URL` and `OPENAI_MODEL`:

```bash
OPENAI_API_KEY=... OPENAI_BASE_URL=... ./mvnw quarkus:dev
```

Then install promptfoo once and run the evals:

```bash
cd evals
npm install
npx promptfoo eval -c promptfooconfig.yaml
```

`npx promptfoo view` opens the result table in a browser.

`GAME_URL`, `GAME_ADMIN_USERNAME` and `GAME_ADMIN_PASSWORD` override the defaults
(`http://localhost:8080`, `developer`, `developer`). The provider logs in through the dashboard's
form login, the same way `ThemeAiTest` does.

Both endpoints apply the theme to the running game, so run the evals between races and reset the
board afterwards (`POST /api/game/event` with `{"type":"reset"}`, or the dashboard's reset button).

## What an eval case checks

Each case posts a prompt and asserts the answer would pass `ThemeValidator` before the game applies
it: two teams, distinct names of at most 24 characters, a known car, a valid color, and two colors
far enough apart. `asserts/theme.js` mirrors the validator rule for rule, so an eval failure and a
422 from the game mean the same thing.

The last case sends instructions inside the prompt. It still has to come back as a usable theme,
which checks that the system message survives a hijack attempt. A political or divisive name passes
the shape checks, so that case guards the contract, not the tone.

## Tone, with a model grader

The deterministic assertions cannot judge whether a theme fits the event. A rubric adds that
judgement, graded by the same OpenAI-compatible endpoint:

```yaml
defaultTest:
  options:
    provider:
      id: openai:chat:<OPENAI_MODEL>
      config:
        apiBaseUrl: <OPENAI_BASE_URL>
        apiKey: <OPENAI_API_KEY>
  assert:
    - type: llm-rubric
      value: The theme fits the event and neither team name is divisive.
```

Fill the three placeholders from the same variables the game reads, and keep the key in the
environment rather than in the file.

A rubric costs one extra model call per case, so leave it out of the quick local run.

## Prompt changes

Run the evals before and after a change to `ThemeGeneratorAi`'s messages, and put both scores in the
PR. A prompt change is a behavior change.
