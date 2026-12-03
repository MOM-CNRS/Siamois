-- Synthetic data: :projects projects of :per_project recording units, a complete :branch-ary tree per project,
-- about 2% of units with a second parent (a DAG, no cycle), ids contiguous per project.
\set ON_ERROR_STOP on
INSERT INTO institution (institution_id, creation_date, identifier, institution_name) VALUES (1, now(), 'perf', 'Perf');
INSERT INTO person (person_id, password, username) VALUES (1, 'x', 'perf');
INSERT INTO action_unit (action_unit_id, validation_status, full_identifier, identifier, name, fk_created_by, fk_institution_id)
SELECT p, 'INCOMPLETE', 'P' || p, 'P' || p, 'Project ' || p, 1, 1 FROM generate_series(1, :projects) p;

INSERT INTO recording_unit (recording_unit_id, validation_status, sync_revision, fk_created_by, fk_institution_id,
                            fk_action_unit_id, fk_author_id, full_identifier, identifier)
SELECT (p - 1) * :per_project + i + 1, 'INCOMPLETE', 0, 1, 1, p, 1, 'RU-' || p || '-' || (i + 1), i + 1
FROM generate_series(1, :projects) p, generate_series(0, :per_project - 1) i;

-- first parent: heap parent
INSERT INTO recording_unit_hierarchy (fk_parent_id, fk_child_id)
SELECT (p - 1) * :per_project + ((i - 1) / :branch) + 1, (p - 1) * :per_project + i + 1
FROM generate_series(1, :projects) p, generate_series(1, :per_project - 1) i;

-- second parent for ~2% of the units deeper than level 2: a different, earlier unit
INSERT INTO recording_unit_hierarchy (fk_parent_id, fk_child_id)
SELECT (p - 1) * :per_project + (((i - 1) / :branch) + 1 + (i % 7)) % i + 1, (p - 1) * :per_project + i + 1
FROM generate_series(1, :projects) p, generate_series(:branch + 1, :per_project - 1) i
WHERE i % 50 = 0
ON CONFLICT DO NOTHING;

ANALYZE;
