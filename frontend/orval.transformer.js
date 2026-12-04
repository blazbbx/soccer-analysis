// Runs on the OpenAPI document before orval generates from it (orval.config.js, input.override.transformer).
// Keeps only the operations of the tags the app calls through the generated client, and only the schemas those
// operations reach. Newer features (homework, sport medical, travel, notifications, profiles) have hand-written
// modules in src/api, so their generated copies would never be used.

const KEPT_TAGS = ['Clubs', 'Cups', 'Teams', 'Team Chat', 'Team Invitations', 'clip-controller', 'match-controller', 'user-controller'];

const SCHEMA_REF = '#/components/schemas/';

/** Every schema name a value refers to, directly or through the schemas it refers to. */
const collectRefs = (value, schemas, found) => {
  if (Array.isArray(value)) {
    value.forEach((item) => collectRefs(item, schemas, found));
    return;
  }
  if (!value || typeof value !== 'object') return;
  for (const [key, inner] of Object.entries(value)) {
    if (key === '$ref' && typeof inner === 'string' && inner.startsWith(SCHEMA_REF)) {
      const name = inner.slice(SCHEMA_REF.length);
      if (!found.has(name)) {
        found.add(name);
        collectRefs(schemas[name], schemas, found);
      }
    } else {
      collectRefs(inner, schemas, found);
    }
  }
};

module.exports = (spec) => {
  const paths = {};
  for (const [path, item] of Object.entries(spec.paths ?? {})) {
    const kept = Object.fromEntries(Object.entries(item).filter(([, operation]) =>
      operation && typeof operation === 'object' && (operation.tags ?? []).some((tag) => KEPT_TAGS.includes(tag))));
    if (Object.keys(kept).length > 0) paths[path] = kept;
  }
  const schemas = spec.components?.schemas ?? {};
  const used = new Set();
  collectRefs(paths, schemas, used);
  return {
    ...spec,
    tags: (spec.tags ?? []).filter((tag) => KEPT_TAGS.includes(tag.name)),
    paths,
    components: {
      ...spec.components,
      schemas: Object.fromEntries(Object.entries(schemas).filter(([name]) => used.has(name))),
    },
  };
};
