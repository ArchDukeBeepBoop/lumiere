package store

// tagClause narrows to titles holding every tag asked for. An episode counts by
// its show's tags, since keywords are kept on the show: a tag page lists the
// films and shows that share it, and an episode query under a show still works.
func (q Query) tagClause(clauses []string, args []any) ([]string, []any) {
	for _, t := range q.Tags {
		clauses = append(clauses,
			`EXISTS (SELECT 1 FROM item_value v
			         WHERE v.item_id IN (i.id, COALESCE(i.series_id, '')) AND v.kind = 'tag'
			           AND lower(v.value) = lower(?))`)
		args = append(args, t)
	}
	return clauses, args
}
