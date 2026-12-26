import { Fragment, useState } from "react";
import { READY } from "../../config/ready";
import { Link, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { AI_DRAFT_COLUMN,
  approvedBasicEditable, byMe, colorEditable, columnCodes, fetchStyle, fetchStyleOptions, groupCodes, HIST_COLUMN, parseJson, revisionMode, styleEditable,
  type ColorRow, type SaleTarget,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { date, dateTime, num, won } from "../../lib/format";
import { countryName, label } from "../../config/codes";
import { ColorDialog, DecisionDialog, InspectionDialog, OriginalStyleDialog, SaleDetailDialog, SizeNoticeDialog, SkuDialog, StageDialog, StyleBasicDialog } from "./StyleDialogs";
import { ContentDialog } from "./ContentDialog";
import { AiCard } from "../../components/ai/AiCard";
import { AGENT } from "../../lib/ai";
import { MediaPanel } from "./MediaPanel";
import { RelationPanel } from "./RelationPanel";
