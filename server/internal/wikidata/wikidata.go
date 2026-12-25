// Package wikidata asks Wikidata two things: whether a person is a woman, for
// authors AniList records no gender for, and which picture is a musician's
// (photos.go). query.wikidata.org is the one host it reaches; what it sends is
// AniList's id or name for a person, and an artist's name.
package wikidata

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

// Gender as Wikidata records it: Woman, Man, or Unknown when the person is
// there with no gender, or with one that is neither.
type Gender string

const (
	Woman   Gender = "woman"
	Man     Gender = "man"
	Unknown Gender = "unknown"
)

var genders = map[string]Gender{
	"Q6581072": Woman, "Q1052281": Woman, // female, trans woman
	"Q6581097": Man, "Q2449503": Man, // male, trans man
}

// writers are the occupations a name match must have — mangaka, novelist,
// writer, comics artist, light novelist, screenwriter, illustrator, author,
// manga artist: an exact name alone finds a footballer as readily as a mangaka.
const writers = "wd:Q191633 wd:Q6625963 wd:Q36180 wd:Q715301 wd:Q1114448 wd:Q28389 wd:Q644687 wd:Q482980 wd:Q10297252"

type Client struct {
	HTTP     *http.Client
	Endpoint string
}

func NewClient() *Client {
	return &Client{HTTP: &http.Client{Timeout: 60 * time.Second}, Endpoint: "https://query.wikidata.org/sparql"}
}

// ByAniList answers for each person Wikidata links to an AniList staff id
// (P11227). Absent: Wikidata has no one with that id.
func (c *Client) ByAniList(ctx context.Context, ids []int) (map[int]Gender, error) {
	vals := make([]string, len(ids))
	for i, id := range ids {
		vals[i] = strconv.Quote(strconv.Itoa(id))
	}
	q := `SELECT ?a ?g WHERE { VALUES ?a { ` + strings.Join(vals, " ") + ` } ?p wdt:P11227 ?a . OPTIONAL { ?p wdt:P21 ?g } }`
	rows, err := c.query(ctx, q)
	if err != nil {
		return nil, err
	}
	out := map[int]Gender{}
	for _, r := range rows {
		if id, err := strconv.Atoi(r["a"]); err == nil {
			out[id] = merge(out[id], r["g"])
		}
	}
	return out, nil
}

// ByName answers for each name that is exactly one writer's on Wikidata.
// Absent: no one, or more than one person, by that name.
func (c *Client) ByName(ctx context.Context, names []string) (map[string]Gender, error) {
	vals := make([]string, 0, len(names))
	for _, n := range names {
		vals = append(vals, strconv.Quote(n)+"@en")
	}
	q := `SELECT ?name ?p ?g WHERE { VALUES ?name { ` + strings.Join(vals, " ") + ` }
		?p rdfs:label|skos:altLabel ?name ; wdt:P31 wd:Q5 ; wdt:P106 ?o . VALUES ?o { ` + writers + ` }
		OPTIONAL { ?p wdt:P21 ?g } }`
	rows, err := c.query(ctx, q)
	if err != nil {
		return nil, err
	}
	people := map[string]map[string]Gender{}
	for _, r := range rows {
		if people[r["name"]] == nil {
			people[r["name"]] = map[string]Gender{}
		}
		people[r["name"]][r["p"]] = merge(people[r["name"]][r["p"]], r["g"])
	}
	out := map[string]Gender{}
	for name, found := range people {
		if len(found) == 1 {
			for _, g := range found {
				out[name] = g
			}
		}
	}
	return out, nil
}

// merge reads one more row for a person: two genders recorded is Unknown.
func merge(had Gender, uri string) Gender {
	g, ok := genders[uri[strings.LastIndex(uri, "/")+1:]]
	if !ok {
		g = Unknown
	}
	if had != "" && had != g {
		return Unknown
	}
	return g
}

func (c *Client) query(ctx context.Context, q string) ([]map[string]string, error) {
	req, err := http.NewRequestWithContext(ctx, "GET", c.Endpoint+"?query="+url.QueryEscape(q), nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Accept", "application/sparql-results+json")
	// Wikidata asks every client to say what it is.
	req.Header.Set("User-Agent", "LumiereServer/1.0 (media server)")
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("wikidata: %s", resp.Status)
	}
	var body struct {
		Results struct {
			Bindings []map[string]struct{ Value string } `json:"bindings"`
		} `json:"results"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&body); err != nil {
		return nil, err
	}
	out := make([]map[string]string, 0, len(body.Results.Bindings))
	for _, b := range body.Results.Bindings {
		row := map[string]string{}
		for k, v := range b {
			row[k] = v.Value
		}
		out = append(out, row)
	}
	return out, nil
}
