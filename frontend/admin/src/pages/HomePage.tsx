import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../lib/session";
import { fetchSummary, type Card } from "../lib/stats";
import { num, won } from "../lib/format";
