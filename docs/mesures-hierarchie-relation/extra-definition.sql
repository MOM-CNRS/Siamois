INSERT INTO custom_field (custom_field_id, answer_type, label, is_system_field, value_binding, field_code)
SELECT v.id, 'RELATION', 'extra ' || v.id, false, NULL, NULL FROM (VALUES (-9001),(-9002)) v(id)
WHERE NOT EXISTS (SELECT 1 FROM custom_field f WHERE f.custom_field_id = v.id);
INSERT INTO relation_definition (fk_source_field_id, fk_target_field_id, kind, is_symmetric, is_hierarchical)
SELECT -9001, -9002, 'SIMPLE', false, true WHERE NOT EXISTS (SELECT 1 FROM relation_definition WHERE fk_source_field_id = -9001);
-- a second hierarchy over the same units: a 7-ary heap per project
INSERT INTO relation_link (fk_relation_definition_id, fk_institution_id, fk_action_unit_id, source_kind, source_id, target_kind, target_id, uncertain, simple)
SELECT (SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -9001), 1, p,
       'RECORDING_UNIT', (p - 1) * 30000 + ((i - 1) / 7) + 1, 'RECORDING_UNIT', (p - 1) * 30000 + i + 1, false, true
FROM generate_series(1, 10) p, generate_series(1, 29999) i ON CONFLICT DO NOTHING;
ANALYZE relation_link;
