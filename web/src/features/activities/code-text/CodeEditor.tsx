'use client';

import { defaultKeymap, history, historyKeymap, indentWithTab } from '@codemirror/commands';
import { javascript } from '@codemirror/lang-javascript';
import { python } from '@codemirror/lang-python';
import { HighlightStyle, indentUnit, syntaxHighlighting } from '@codemirror/language';
import { Compartment, EditorState } from '@codemirror/state';
import { EditorView, keymap, lineNumbers } from '@codemirror/view';
import { tags } from '@lezer/highlight';
import { useEffect, useRef } from 'react';
import type { CodeLanguage } from '../types';

/**
 * Ô soạn mã có tô màu (B27, U19), CodeMirror 6, chỉ nạp khi bài mở (`next/dynamic` ở nơi dùng). Màu lấy từ biến CSS của app (sáng và tối). Mã là chữ thuần: không
 * bao giờ render thành HTML. Tab thụt dòng; để rời ô bằng bàn phím, bấm Esc rồi Tab (CodeMirror giữ Tab cho thụt dòng, theo hướng dẫn tiếp cận của nó).
 */
const highlight = HighlightStyle.define([
  { tag: [tags.keyword, tags.controlKeyword, tags.definitionKeyword, tags.moduleKeyword], color: 'var(--code-keyword, #7c3aed)', fontWeight: '600' },
  { tag: [tags.string, tags.special(tags.string)], color: 'var(--code-string, #047857)' },
  { tag: [tags.number, tags.bool, tags.null], color: 'var(--code-number, #b45309)' },
  { tag: [tags.comment, tags.lineComment, tags.blockComment], color: 'var(--code-comment, #6b7280)', fontStyle: 'italic' },
  { tag: [tags.function(tags.variableName), tags.function(tags.propertyName)], color: 'var(--code-function, #1d4ed8)' },
  { tag: [tags.operator, tags.punctuation], color: 'var(--code-operator, #374151)' },
]);

const theme = EditorView.theme({
  '&': { fontSize: '15px', border: '2px solid var(--color-control, #cbd5e1)', borderRadius: '12px', backgroundColor: 'var(--color-surface, #fff)', color: 'var(--color-ink, #111827)' },
  '&.cm-focused': { outline: '2px solid var(--color-accent, #2563eb)', outlineOffset: '2px' },
  '.cm-scroller': { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace', lineHeight: '1.55', minHeight: '220px', maxHeight: '60vh' },
  '.cm-gutters': { backgroundColor: 'var(--color-raised, #f1f5f9)', color: 'var(--color-muted, #64748b)', border: 'none', borderRadius: '12px 0 0 12px' },
  '.cm-content': { padding: '8px 0' },
});

export default function CodeEditor({ value, onChange, language, readOnly = false, ariaLabel }: { value: string; onChange: (value: string) => void; language: CodeLanguage; readOnly?: boolean; ariaLabel: string }) {
  const host = useRef<HTMLDivElement>(null);
  const view = useRef<EditorView | null>(null);
  const languageSlot = useRef(new Compartment());
  const editableSlot = useRef(new Compartment());
  const onChangeRef = useRef(onChange);
  useEffect(() => {
    onChangeRef.current = onChange;
  });

  useEffect(() => {
    if (!host.current) return;
    const instance = new EditorView({
      parent: host.current,
      state: EditorState.create({
        doc: value,
        extensions: [
          lineNumbers(),
          history(),
          keymap.of([...defaultKeymap, ...historyKeymap, indentWithTab]),
          indentUnit.of('    '),
          syntaxHighlighting(highlight),
          theme,
          EditorView.lineWrapping,
          EditorView.contentAttributes.of({ 'aria-label': ariaLabel, spellcheck: 'false', autocapitalize: 'off', autocorrect: 'off' }),
          languageSlot.current.of(language === 'PYTHON' ? python() : javascript()),
          editableSlot.current.of([EditorView.editable.of(!readOnly), EditorState.readOnly.of(readOnly)]),
          EditorView.updateListener.of((update) => {
            if (update.docChanged) onChangeRef.current(update.state.doc.toString());
          }),
        ],
      }),
    });
    view.current = instance;
    return () => {
      instance.destroy();
      view.current = null;
    };
    // Dựng một lần; giá trị, ngôn ngữ và chế độ chỉ đọc đổi thì cập nhật ở các effect dưới (không dựng lại, giữ con trỏ và lịch sử).
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const instance = view.current;
    if (instance && instance.state.doc.toString() !== value) instance.dispatch({ changes: { from: 0, to: instance.state.doc.length, insert: value } });
  }, [value]);

  useEffect(() => {
    view.current?.dispatch({ effects: languageSlot.current.reconfigure(language === 'PYTHON' ? python() : javascript()) });
  }, [language]);

  useEffect(() => {
    view.current?.dispatch({ effects: editableSlot.current.reconfigure([EditorView.editable.of(!readOnly), EditorState.readOnly.of(readOnly)]) });
  }, [readOnly]);

  return <div ref={host} />;
}
