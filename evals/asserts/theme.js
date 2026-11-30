// Mirrors ThemeValidator in the game. A theme the model returns has to pass it before the game
// applies it, so the eval checks the same rules: an answer that would be rejected is a failure
// even when the JSON parses.

const ALLOWED_CARS = new Set([
  'car-barbie',
  'car-blue-convertible',
  'car-classic-black',
  'car-grey',
  'car-orange',
  'car-red',
  'car-ski',
]);
const ALLOWED_LOGOS = new Set(['ibm', 'redhat']);
const COLOR = /^(#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}|[a-zA-Z]{3,20})$/;
const MAX_NAME_LENGTH = 24;
const MIN_COLOR_DISTANCE = 60;

function rgb(color) {
  if (!color || !color.startsWith('#')) {
    return null;
  }
  let hex = color.slice(1);
  if (hex.length === 3) {
    hex = hex[0] + hex[0] + hex[1] + hex[1] + hex[2] + hex[2];
  }
  if (hex.length !== 6) {
    return null;
  }
  return [0, 2, 4].map((i) => parseInt(hex.slice(i, i + 2), 16));
}

function colorDistance(a, b) {
  const ca = rgb(a);
  const cb = rgb(b);
  if (!ca || !cb) {
    return null;
  }
  return Math.sqrt(
    (ca[0] - cb[0]) ** 2 + (ca[1] - cb[1]) ** 2 + (ca[2] - cb[2]) ** 2,
  );
}

function validate(theme) {
  const errors = [];
  const teams = theme.teams || [];
  if (teams.length !== 2) {
    errors.push(`Expected 2 teams, got ${teams.length}`);
  }
  const ids = new Set();
  const names = new Set();
  for (const team of teams) {
    if (ids.has(team.id)) {
      errors.push(`Duplicate team id ${team.id}`);
    }
    ids.add(team.id);
    if (!team.name || !team.name.trim()) {
      errors.push('A team name is blank');
    } else {
      if (team.name.length > MAX_NAME_LENGTH) {
        errors.push(`Team name is longer than ${MAX_NAME_LENGTH} characters: ${team.name}`);
      }
      if (names.has(team.name.toLowerCase())) {
        errors.push(`Duplicate team name: ${team.name}`);
      }
      names.add(team.name.toLowerCase());
    }
    if (!team.color || !team.color.trim()) {
      errors.push('A team color is blank');
    }
    if (team.accent !== null && team.accent !== undefined && !COLOR.test(team.accent)) {
      errors.push(`Invalid accent color: ${team.accent}`);
    }
    if (team.logo !== null && team.logo !== undefined && !ALLOWED_LOGOS.has(team.logo)) {
      errors.push(`Unknown logo: ${team.logo}`);
    }
    if (!ALLOWED_CARS.has(team.car)) {
      errors.push(`Unknown car: ${team.car}`);
    }
  }
  if (teams.length === 2) {
    const distance = colorDistance(teams[0].color, teams[1].color);
    if (distance !== null && distance < MIN_COLOR_DISTANCE) {
      errors.push('The two team colors are too similar to tell apart');
    }
  }
  return errors;
}

module.exports = (output, context) => {
  let wrapper;
  try {
    wrapper = JSON.parse(output);
  } catch (e) {
    return { pass: false, score: 0, reason: `Output is not JSON: ${output}` };
  }
  if (wrapper.status !== 200) {
    const detail = wrapper.body?.errors ?? wrapper.body;
    return { pass: false, score: 0, reason: `HTTP ${wrapper.status}: ${JSON.stringify(detail)}` };
  }
  const errors = validate(wrapper.body);
  const expectedId = context?.vars?.endpoint === 'suggest-names' ? 'custom' : 'ai';
  if (wrapper.body.id !== expectedId) {
    errors.push(`Expected theme id "${expectedId}", got "${wrapper.body.id}"`);
  }
  if (errors.length > 0) {
    return { pass: false, score: 0, reason: errors.join('; ') };
  }
  return { pass: true, score: 1, reason: 'Theme passes the same rules the game applies' };
};
