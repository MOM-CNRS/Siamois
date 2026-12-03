#!/bin/bash
# usage: p.sh DB [psql args]
DB=$1; shift
PGPASSWORD=pg exec psql -h localhost -p 55432 -U postgres -d "$DB" -At "$@"
