-- Map focus (camera viewpoints) was removed from the product; the table was never used and holds no data.
-- Its indexes (idx_map_focus_context, idx_map_focus_active) are dropped with it.
DROP TABLE IF EXISTS historical_schema.map_focus;
