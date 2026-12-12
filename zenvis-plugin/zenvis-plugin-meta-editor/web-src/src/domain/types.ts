export type JsonPrimitive = string | number | boolean | null;
export type JsonValue = JsonPrimitive | JsonValue[] | { [key: string]: JsonValue };
export type ExtraFields = Record<string, JsonValue>;

export interface MetaTtl {
  column: string;
  expire_after: number;
  unit: string;
  extra?: ExtraFields;
}

export interface MetaAutoCreate {
  engine: string;
  order_by: string[];
  partition_by?: string;
  ttl?: MetaTtl;
  extra?: ExtraFields;
}

export interface MetaEntity {
  id?: number;
  name: string;
  label: string;
  description: string;
  table_name: string;
  data_source: string;
  sort_column?: string;
  auto_create?: MetaAutoCreate;
  extra?: ExtraFields;
}

export interface MetaLinkCondition {
  field: string;
  operator: string;
  value?: string;
  extra?: ExtraFields;
}

export interface MetaAttribute {
  id?: number;
  entity: string;
  name: string;
  label: string;
  description: string;
  column_name: string;
  column_type: string;
  operators: string[];
  display_selected?: boolean;
  must_candidate?: boolean;
  auto_complete?: boolean;
  copyable?: boolean;
  required?: boolean;
  mapping?: Record<string, JsonValue>;
  enums?: string[];
  display_type?: string;
  display_name?: string;
  search_type?: string;
  retrieval_type?: string;
  link_template?: string;
  link_condition?: MetaLinkCondition;
  extra?: ExtraFields;
}

export interface MetaOperator {
  id?: number;
  name: string;
  label: string;
  extra?: ExtraFields;
}

export interface MetaDocument {
  entity: MetaEntity[];
  attribute: MetaAttribute[];
  operator: MetaOperator[];
  extra?: ExtraFields;
}

export type ViewMode = 'visual' | 'config';
export type Severity = 'error' | 'warning' | 'info';
export type DiagnosticColumn =
  | 'name'
  | 'column_name'
  | 'label'
  | 'column_type'
  | 'display_selected'
  | 'required'
  | 'copyable'
  | 'search_type'
  | 'operators'
  | 'description'
  | 'entity';

export interface DiagnosticFocus {
  entityName?: string;
  attributeIndex?: number;
  operatorIndex?: number;
  column?: DiagnosticColumn;
  line?: number;
  columnNumber?: number;
}

export interface Diagnostic {
  id: string;
  code: string;
  severity: Severity;
  path: string;
  message: string;
  hint?: string;
  fileId?: string;
  fileName?: string;
  focus?: DiagnosticFocus;
}

export interface Repair {
  path: string;
  message: string;
}

export interface JsonParseFailure {
  message: string;
  position?: number;
  line: number;
  column: number;
}

export interface HistorySnapshot {
  text: string;
  doc: MetaDocument;
  label: string;
}

export interface WorkspaceFile {
  id: string;
  fileName: string;
  text: string;
  doc: MetaDocument;
  parseError?: JsonParseFailure;
  mode: ViewMode;
  activeEntity: string;
  navSection: 'fields' | 'operators';
  history: HistorySnapshot[];
  historyIndex: number;
}

export interface ImportItem {
  fileName?: string;
  text: string;
}
