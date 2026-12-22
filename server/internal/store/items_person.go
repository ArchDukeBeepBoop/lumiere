package store

// personClause narrows to titles crediting these people — and, where asked,
// only as these kinds of credit. A person page splits by what someone did:
// "Appears in" asks for Actor and GuestStar, Directed for Director.
func (q Query) personClause(clauses []string, args []any) ([]string, []any) {
	if len(q.PersonIDs) == 0 {
		return clauses, args
	}
	clause := `EXISTS (SELECT 1 FROM person p WHERE p.item_id = i.id
	           AND p.person_id IN (` + placeholders(len(q.PersonIDs)) + `)`
	for _, p := range q.PersonIDs {
		args = append(args, p)
	}
	if len(q.PersonTypes) > 0 {
		clause += ` AND p.type IN (` + placeholders(len(q.PersonTypes)) + `)`
		for _, t := range q.PersonTypes {
			args = append(args, t)
		}
	}
	return append(clauses, clause+`)`), args
}
