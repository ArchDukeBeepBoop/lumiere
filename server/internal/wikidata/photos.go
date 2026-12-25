package wikidata

import (
	"context"
	"net/url"
	"strconv"
	"strings"
)

// Photos answers with a picture's file name on Wikimedia Commons for each name
// that is exactly one musician's or band's: one with a MusicBrainz artist id
// (P434). Absent: no one by that name, no picture, or more than one of them —
// a guess would put a stranger's face on an artist.
func (c *Client) Photos(ctx context.Context, names []string) (map[string]string, error) {
	vals := make([]string, 0, 2*len(names))
	for _, n := range names {
		// "mul" is where Wikidata keeps a name that is the same in every language.
		vals = append(vals, strconv.Quote(n)+"@en", strconv.Quote(n)+"@mul")
	}
	rows, err := c.query(ctx, `SELECT ?name ?p ?pic WHERE { VALUES ?name { `+strings.Join(vals, " ")+` }
		?p rdfs:label|skos:altLabel ?name ; wdt:P434 ?mb . OPTIONAL { ?p wdt:P18 ?pic } }`)
	if err != nil {
		return nil, err
	}
	people := map[string]map[string]string{}
	for _, r := range rows {
		if people[r["name"]] == nil {
			people[r["name"]] = map[string]string{}
		}
		file := commonsFile(r["pic"])
		// Of several pictures, the same one every time.
		if had := people[r["name"]][r["p"]]; had == "" || (file != "" && file < had) {
			people[r["name"]][r["p"]] = file
		}
	}
	out := map[string]string{}
	for name, found := range people {
		for _, file := range found {
			if len(found) == 1 && file != "" {
				out[name] = file
			}
		}
	}
	return out, nil
}

// commonsFile is the file name in http://commons.wikimedia.org/wiki/Special:FilePath/<name>.
func commonsFile(uri string) string {
	name, err := url.PathUnescape(uri[strings.LastIndex(uri, "/")+1:])
	if err != nil {
		return ""
	}
	return name
}
