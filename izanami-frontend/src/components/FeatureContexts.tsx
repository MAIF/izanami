import { constraints, type } from "@maif/react-forms";
import { Form } from "../components/Form";
import * as React from "react";
import { JSX, useState } from "react";
import { IzanamiContext } from "../securityContext";

import { TContext } from "../utils/types";
import { useQuery } from "@tanstack/react-query";
import { GlobalContextIcon } from "../utils/icons";
import { FEATURE_NAME_REGEXP } from "../utils/patterns";
import { Loader } from "./Loader";
import { LocalContext } from "./ContextTreeLocalContext";
import { Tooltip } from "./Tooltip";

type TOverloadRender = (
  context: TContext,
  parents: TContext[],
  path: string,
  modificationRight: boolean,
) => JSX.Element | JSX.Element[];

export function FeatureContexts(props: {
  open: string[];
  deleteContext: (path: string) => Promise<void>;
  createSubContext: (path: string, name: string) => Promise<void>;
  updateContextProtection: (v: {
    path: string;
    name: string;
    protected: boolean;
    global: boolean;
  }) => Promise<void>;
  fetchContexts: () => Promise<TContext[]>;
  overloadRender?: TOverloadRender;
  refreshKey: string;
  modificationRight: boolean;
  allowGlobalContextDelete: boolean;
  allowProtectedContextUpdate: boolean;
}): JSX.Element {
  const {
    open,
    createSubContext,
    fetchContexts,
    modificationRight,
    deleteContext,
    overloadRender,
    refreshKey,
    allowGlobalContextDelete,
    updateContextProtection,
    allowProtectedContextUpdate,
  } = props;

  const [creating, setCreating] = useState(false);
  const contextQuery = useQuery({
    queryKey: [refreshKey],
    queryFn: () => fetchContexts(),
  });

  const { askConfirmation, askInputConfirmation } = React.useContext(IzanamiContext);

  if (contextQuery.data) {
    return (
      <LocalContext.Provider
        value={{
          allContexts: contextQuery.data,
          hasRightOverProtectedContexts: allowProtectedContextUpdate,
          hasUpdateDeleteRight: modificationRight,
          open,
          createSubContextCallback: (path, name) => {
            return createSubContext(path, name);
          },
          updateContextProtection(v) {
            return updateContextProtection(v);
          },
          deleteContextCallback: (path, context) => {
            if (context.protected) {
              return askInputConfirmation(
                <>
                  Are you sure you want to delete protected context {path} ?
                  <br />
                  All subcontexts and their overloads will be lost !<br />
                  Please confirm by typing context name below.
                  <Tooltip id="protected-context-delete-confirmation">
                    Typing context name is required since this context is protected.
                  </Tooltip>
                </>,
                () => deleteContext(path),
                context.name,
                `Delete context ${context.name}`,
              );
            } else {
              return askConfirmation(
                <>
                  Are you sure you want to delete context {path} ?
                  <br />
                  All subcontexts and their overloads will be lost !
                </>,
                () => deleteContext(path),
              );
            }
          },
        }}
      >
        <div className="d-flex flex-wrap align-items-center">
          <h1>Contexts</h1>
          {modificationRight && !creating && contextQuery.data.length > 0 && (
            <button
              className="btn btn-secondary btn-sm mb-2 ms-3"
              type="button"
              onClick={() => setCreating(true)}
            >
              Create new context
            </button>
          )}
        </div>
        {creating && (
          <div className="sub-container animation-right-to-left">
            <h4>Create new context</h4>
            <Form
              schema={{
                name: {
                  type: type.string,
                  required: true,
                  label: "Name",
                  placeholder: "Context name",
                  constraints: [
                    constraints.matches(
                      FEATURE_NAME_REGEXP,
                      `Context name must match ${FEATURE_NAME_REGEXP} regex`,
                    ),
                  ],
                  props: {
                    autoFocus: true,
                  },
                },
              }}
              onClose={() => setCreating(false)}
              onSubmit={({ name }) => createSubContext("", name).then(() => setCreating(false))}
            />
          </div>
        )}
        {contextQuery.data.length === 0 && !creating && (
          <div className="empty-state">
            <div className="empty-state__text">
              There is no {allowGlobalContextDelete ? "global" : ""} context
              {modificationRight ? "" : " you can see"} for this{" "}
              {allowGlobalContextDelete ? "tenant" : "project"}.
            </div>
            {modificationRight && (
              <button
                type="button"
                className="btn btn-primary btn-lg"
                onClick={() => setCreating(true)}
              >
                Create new context
              </button>
            )}
          </div>
        )}
        <FeatureContextTree
          contexts={contextQuery.data}
          overloadRender={overloadRender}
          allowGlobalContextDelete={allowGlobalContextDelete ?? false}
        />
      </LocalContext.Provider>
    );
  } else if (contextQuery.error) {
    return <div>Failed to fetch contexts</div>;
  } else {
    return <Loader message="Loading contexts..." />;
  }
}

function isOpen(currentPath: string, open: string[]) {
  return open.some((path) => path.startsWith(currentPath.substring(1)));
}

function isOpenExact(currentPath: string, open: string[]) {
  return open.some((path) => path === currentPath.substring(1));
}

function Overloads({
  context,
  path,
  parents,
  defaultOpen,
  overloadRender,
}: {
  context: TContext;
  path: string;
  parents: TContext[];
  defaultOpen: boolean;
  overloadRender: TOverloadRender;
}) {
  const [overloadDisplayed, setOverloadDisplay] = useState(defaultOpen);
  const icon = overloadDisplayed ? "bi-caret-down-fill animation-rotate" : "bi-caret-right-fill";
  const { hasUpdateDeleteRight } = React.useContext(LocalContext);
  const overloads = context.overloads;

  return (
    <div className="context-overloads">
      <a
        href="#"
        onClick={(e) => {
          e.preventDefault();
          setOverloadDisplay((displayed) => !displayed);
        }}
      >
        <i className={`bi ${icon}`} aria-hidden></i> {overloads.length || "no"} overload
        {overloads.length === 1 ? "" : "s"}
      </a>
      <div className="context-overloads__content">
        {overloadDisplayed && overloadRender(context, parents, path, hasUpdateDeleteRight)}
      </div>
    </div>
  );
}

function FeatureContextTree(props: {
  contexts: TContext[];
  overloadRender?: TOverloadRender;
  allowGlobalContextDelete: boolean;
}): JSX.Element {
  const { contexts, overloadRender, allowGlobalContextDelete } = props;
  const {
    hasUpdateDeleteRight,
    open,
    deleteContextCallback,
    updateContextProtection,
    hasRightOverProtectedContexts,
  } = React.useContext(LocalContext);
  const { askConfirmation, askInputConfirmation } = React.useContext(IzanamiContext);

  function contextToTreeNode(
    contexts: TContext[],
    path = "",
    parents: TContext[] = [],
  ): TreeNode<{
    context: TContext;
    path: string;
    parents: TContext[];
  }>[] {
    return contexts.map((ctx) => {
      const nonLeafChildren = contextToTreeNode(ctx.children, `${path}/${ctx.name}`, [
        ...parents,
        ctx,
      ]);
      return {
        options: hasUpdateDeleteRight
          ? [
              ...(!ctx.protected || hasRightOverProtectedContexts
                ? [
                    {
                      icon: <>Add subcontext</>,
                      form: (submit: any, cancel: any) => {
                        const { createSubContextCallback } = React.useContext(LocalContext);
                        return (
                          <div className="sub-container animation-pop-up mt-2">
                            <h4>Add subcontext</h4>
                            <Form
                              schema={{
                                name: {
                                  type: type.string,
                                  label: "Name",
                                  placeholder: "Context name",
                                  required: true,
                                  constraints: [
                                    constraints.matches(
                                      FEATURE_NAME_REGEXP,
                                      `Context name must match ${FEATURE_NAME_REGEXP} regex`,
                                    ),
                                  ],
                                  props: {
                                    autoFocus: true,
                                  },
                                },
                              }}
                              footer={({ valid }: { valid: () => void }) => {
                                return (
                                  <div className="d-flex justify-content-end">
                                    <button
                                      type="button"
                                      className="btn btn--danger-light m-2"
                                      onClick={() => cancel()}
                                    >
                                      Cancel
                                    </button>
                                    <button className="btn btn-primary m-2" onClick={valid}>
                                      Save
                                    </button>
                                  </div>
                                );
                              }}
                              onSubmit={({ name }) =>
                                createSubContextCallback(`${path}/${ctx.name}`, name).then(() =>
                                  submit(),
                                )
                              }
                            />
                          </div>
                        );
                      },
                    },
                  ]
                : []),
              ...(hasRightOverProtectedContexts && (!ctx.global || allowGlobalContextDelete)
                ? [
                    {
                      icon: <>{ctx.protected ? "Unprotect context" : "Protect context"}</>,
                      action: () => {
                        if (ctx.protected) {
                          return askInputConfirmation(
                            <>
                              Are you sure you want to unprotected context {ctx.name} ?<br />
                              This will allow any user with at least "Write" right{" "}
                              {ctx.global ? "on tenant" : "on project"} to:
                              <ul>
                                <li>Add, edit or delete overload for this context</li>
                                <li>
                                  Delete this context and every subcontexts with their overloads
                                  (except if one subcontext is protected).
                                </li>
                              </ul>
                              Please confirm by typing context name below.
                            </>,
                            () => {
                              return updateContextProtection({
                                path: path,
                                name: ctx.name,
                                protected: !ctx.protected,
                                global: ctx.global,
                              });
                            },
                            ctx.name,
                          );
                        } else {
                          return askConfirmation(
                            <>
                              Are you sure you want to protect context {ctx.name} ?<br />
                              Only users with Admin right {ctx.global
                                ? "on tenant"
                                : "on project"}{" "}
                              will be able to:
                              <ul>
                                <li>Add, edit or delete overload for this context</li>
                                <li>Delete this context and every subcontexts their overloads.</li>
                              </ul>
                            </>,
                            () => {
                              return updateContextProtection({
                                path: path,
                                name: ctx.name,
                                protected: !ctx.protected,
                                global: ctx.global,
                              });
                            },
                          );
                        }
                      },
                    },
                  ]
                : []),
              ...((ctx.global && !allowGlobalContextDelete) ||
              (ctx.protected && !hasRightOverProtectedContexts)
                ? []
                : [
                    {
                      icon: <>Delete</>,
                      action: () => deleteContextCallback(`${path}/${ctx.name}`, ctx),
                    },
                  ]),
            ]
          : [],
        name: ctx.name,
        children: nonLeafChildren,
        payload: {
          context: ctx,
          path: `${path}/${ctx.name}`,
          parents: [...parents, ctx],
        },
        defaultOpened: isOpen(`${path}/${ctx.name}`, open),
      };
    });
  }

  return (
    <TreeRoot
      nodes={contextToTreeNode(contexts, "", [])}
      labelRender={(node) => {
        const protectedIcon = node.payload.context.protected ? (
          <>
            <i className="fa-solid fa-lock fs-6" aria-label="protected"></i>
          </>
        ) : (
          <></>
        );
        return (
          <span className="context-label">
            {node.name}
            {node.payload.context.global && <GlobalContextIcon />}
            {protectedIcon}
          </span>
        );
      }}
      payloadRender={
        overloadRender
          ? ({ payload: { context, path, parents } }) => (
              <Overloads
                context={context}
                path={path}
                parents={parents}
                defaultOpen={isOpenExact(path, open)}
                overloadRender={overloadRender}
              />
            )
          : undefined
      }
    />
  );
}

type TOption =
  | { icon: JSX.Element; action: () => void }
  | {
      icon: JSX.Element;
      form: (submit: () => void, cancel: () => void) => JSX.Element;
    };

interface TreeNode<T> {
  name: string;
  children: TreeNode<T>[];
  payload: T;
  options: TOption[];
  defaultOpened: boolean;
}

function TreeRoot<T>(props: {
  nodes: TreeNode<T>[];
  payloadRender?: (props: { payload: T }) => JSX.Element;
  labelRender?: (node: TreeNode<T>) => JSX.Element;
}): JSX.Element {
  return (
    <>
      {props.nodes.map((n, index) => (
        <EditableTree
          node={n}
          key={index}
          payloadRender={props.payloadRender}
          root={true}
          labelRender={props.labelRender}
        />
      ))}
    </>
  );
}

function defaultForm() {
  return <></>;
}

function EditableTree<T>({
  root = false,
  ...props
}: {
  node: TreeNode<T>;
  payloadRender?: (props: { payload: T }) => JSX.Element;
  root?: boolean;
  labelRender?: (node: TreeNode<T>) => JSX.Element;
}): JSX.Element {
  const { node, payloadRender, labelRender } = props;
  const { name, defaultOpened } = node;

  const [isOpen, setOpen] = useState(defaultOpened);
  const [form, setForm] = useState<(submit: () => void, cancel: () => void) => JSX.Element>(
    () => defaultForm,
  );

  const icon = isOpen ? "bi-caret-down animation-rotate" : "bi-caret-right";
  const isOpenable = Boolean(payloadRender || node?.children?.length > 0);

  return (
    <div
      className={`izanami-tree-node ${isOpen ? "izanami-tree-node--open" : ""} ${root ? "" : "izanami-tree-node--child"}`}
    >
      <div>
        <div className="d-flex flex-wrap align-items-center gap-1">
          <a
            className={`izanami-tree-node__link ${
              isOpenable ? "" : "izanami-tree-node__link--inactive"
            } d-flex flex-row justify-content-center align-items-center gap-1`}
            href="#"
            onClick={(e) => {
              e.preventDefault();
              if (isOpenable) {
                setOpen((open) => !open);
              }
            }}
          >
            <i
              className={`bi ${icon} izanami-tree-node__icon ${isOpenable ? "" : "izanami-tree-node__icon--inactive"}`}
              aria-hidden
            ></i>{" "}
            {labelRender ? labelRender(node) : name}
          </a>{" "}
          {node.options?.length > 0 && (
            <div className="dropdown d-inline-block">
              <button
                className="btn btn-secondary dropdown-toggle izanami-tree-node__actions"
                type="button"
                data-bs-toggle="dropdown"
                aria-expanded="false"
              >
                <i className="bi bi-three-dots-vertical" aria-label="actions"></i>
              </button>
              <ul className="dropdown-menu">
                {node.options.map(({ icon, ...rest }, index) => {
                  return (
                    <li
                      key={index}
                      onClick={() => {
                        if ("form" in rest) {
                          setForm(() => rest.form);
                        } else {
                          rest.action();
                        }
                      }}
                    >
                      <a className="dropdown-item" href="#" onClick={(e) => e.preventDefault()}>
                        {icon}
                      </a>
                    </li>
                  );
                })}
              </ul>
            </div>
          )}
        </div>
        {isOpen && (
          <>
            {payloadRender?.({ payload: node.payload })}
            {node.children.map((child, index) => (
              <>
                <EditableTree
                  node={child}
                  key={index}
                  payloadRender={payloadRender as any}
                  labelRender={labelRender}
                />
              </>
            ))}
          </>
        )}
        <div className="izanami-tree-node__form">
          {form(
            () => {
              setOpen(true);
              setForm(() => defaultForm);
            },
            () => {
              setForm(() => defaultForm);
            },
          )}
        </div>
      </div>
    </div>
  );
}
