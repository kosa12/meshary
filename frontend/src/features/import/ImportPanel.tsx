import { FolderUp, Paperclip } from 'lucide-react'
import { useRef, useState } from 'react'
import { isSupported, MAX_FILES, planImport, readFiles, type GroupMode, type ImportFile } from './grouping'
import { ImportPreview, type PreviewGroup } from './ImportPreview'
import { ImportProgress } from './ImportProgress'
import { retryable, runGroup, SessionExpired, startRun, summarize, type GroupRun } from './runner'

type Phase = 'choose' | 'preview' | 'running' | 'finished'

export function ImportPanel({ refreshSession, close }: { refreshSession: () => Promise<void>; close: (changed: boolean) => void }) {
  const [phase, setPhase] = useState<Phase>('choose')
  const [selection, setSelection] = useState<ImportFile[]>([])
  const [mode, setMode] = useState<GroupMode>('folder')
  const [groups, setGroups] = useState<PreviewGroup[]>([])
  const [run, setRun] = useState<GroupRun[]>([])
  const [error, setError] = useState('')
  const controller = useRef<AbortController | null>(null)
  const started = useRef(false)

  function plan(files: ImportFile[], next: GroupMode) {
    setMode(next)
    setGroups(planImport(files, next).map((group) => ({ ...group, included: true })))
  }

  function choose(list: FileList | null) {
    if (!list || list.length === 0) return
    if (list.length > MAX_FILES) {
      setError(`Choose at most ${MAX_FILES} files at a time. Import a larger library in several parts.`)
      return
    }
    setError('')
    const files = readFiles(list)
    setSelection(files)
    plan(files, mode)
    setPhase('preview')
  }

  const skipped = selection.filter((entry) => !isSupported(entry.path)).length

  function update(key: string, patch: Partial<GroupRun>) {
    setRun((current) => current.map((group) => group.key === key ? { ...group, ...patch } : group))
  }

  function updateFile(key: string, fileId: string, patch: Partial<GroupRun['files'][number]>) {
    setRun((current) => current.map((group) => group.key !== key ? group : {
      ...group, files: group.files.map((file) => file.id === fileId ? { ...file, ...patch } : file),
    }))
  }

  async function execute(batch: GroupRun[]) {
    started.current = true
    controller.current = new AbortController()
    setRun(batch)
    setPhase('running')
    setError('')
    try {
      for (const group of batch) {
        if (summarize(group) === 'done') continue
        if (controller.current.signal.aborted) {
          update(group.key, { status: 'cancelled' })
          continue
        }
        await runGroup(group, update, updateFile, controller.current.signal)
      }
    } catch (failure) {
      if (failure instanceof SessionExpired) {
        await refreshSession()
        return
      }
      setError(failure instanceof Error ? failure.message : 'The import stopped unexpectedly.')
    }
    setPhase('finished')
  }

  return (
    <section aria-label="Import models">
      <h3>Import models</h3>
      {error && <p role="alert">{error}</p>}
      {phase === 'choose' && (
        <div className="file-drop import-choose">
          <p>Choose a folder or several files. You can review how they are grouped before anything is created.</p>
          <div className="pick-row">
          <label className="file-pick"><FolderUp size={16} aria-hidden="true" />Choose a folder<input type="file" multiple onChange={(event) => { choose(event.currentTarget.files); event.currentTarget.value = '' }}
            {...{ webkitdirectory: '' }} /></label>
          <label className="file-pick"><Paperclip size={16} aria-hidden="true" />Choose files<input type="file" multiple onChange={(event) => { choose(event.currentTarget.files); event.currentTarget.value = '' }} /></label>
          <button type="button" onClick={() => close(false)}>Cancel</button>
          </div>
        </div>
      )}
      {phase === 'preview' && (
        <ImportPreview groups={groups} mode={mode} skipped={skipped} onMode={(next) => plan(selection, next)}
          onChange={(key, patch) => setGroups((current) => current.map((group) => group.key === key ? { ...group, ...patch } : group))}
          onStart={() => void execute(startRun(groups.filter((group) => group.included && group.title.trim() !== '')))}
          onCancel={() => close(false)} />
      )}
      {(phase === 'running' || phase === 'finished') && (
        <ImportProgress groups={run} running={phase === 'running'} onCancel={() => controller.current?.abort()}
          onRetry={() => void execute(retryable(run))} onDone={() => close(started.current)} />
      )}
    </section>
  )
}
