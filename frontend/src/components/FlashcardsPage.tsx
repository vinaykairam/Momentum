import { PageLoading, PageShell } from '@/components/PageShell'
import { Button } from '@/components/ui/button'
import { api, type Flashcard } from '@/lib/api'
import { cn } from '@/lib/utils'
import { useQuery } from '@tanstack/react-query'
import { AnimatePresence, motion } from 'framer-motion'
import { ChevronLeft, ChevronRight, Shuffle } from 'lucide-react'
import { useEffect, useMemo, useState } from 'react'

interface FlashcardsPageProps {
  onBack: () => void
}

const ease = [0.25, 0.1, 0.25, 1] as const
const ALL = 'All'

function shuffled<T>(list: T[]): T[] {
  const copy = [...list]
  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1))
    ;[copy[i], copy[j]] = [copy[j], copy[i]]
  }
  return copy
}

function cardKey(card: Flashcard) {
  return card.item_id
}

export function FlashcardsPage({ onBack }: FlashcardsPageProps) {
  const { data, isLoading, error } = useQuery({
    queryKey: ['flashcards'],
    queryFn: api.getFlashcards,
  })

  const [subject, setSubject] = useState(ALL)
  const [order, setOrder] = useState<number[] | null>(null) // item_ids when shuffled
  const [index, setIndex] = useState(0)
  const [flipped, setFlipped] = useState(false)

  const subjects = useMemo(() => {
    const names: string[] = []
    for (const card of data ?? []) if (!names.includes(card.subject)) names.push(card.subject)
    return names
  }, [data])

  const deck = useMemo(() => {
    const cards = (data ?? []).filter((card) => subject === ALL || card.subject === subject)
    if (!order) return cards
    const byId = new Map(cards.map((card) => [cardKey(card), card]))
    return order.map((id) => byId.get(id)).filter((card): card is Flashcard => Boolean(card))
  }, [data, subject, order])

  const current = deck[Math.min(index, Math.max(deck.length - 1, 0))] ?? null

  const go = (next: number) => {
    if (deck.length === 0) return
    setIndex((next + deck.length) % deck.length)
    setFlipped(false)
  }

  const chooseSubject = (name: string) => {
    setSubject(name)
    setOrder(null)
    setIndex(0)
    setFlipped(false)
  }

  const shuffle = () => {
    const ids = (data ?? []).filter((card) => subject === ALL || card.subject === subject).map(cardKey)
    setOrder(shuffled(ids))
    setIndex(0)
    setFlipped(false)
  }

  const jumpTo = (card: Flashcard) => {
    const position = deck.findIndex((c) => cardKey(c) === cardKey(card))
    if (position >= 0) {
      setIndex(position)
      setFlipped(false)
      window.scrollTo({ top: 0, behavior: 'smooth' })
    }
  }

  useEffect(() => {
    const handler = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null
      if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return
      if (e.key === 'ArrowRight') go(index + 1)
      else if (e.key === 'ArrowLeft') go(index - 1)
      else if (e.key === ' ' || e.key === 'Enter') {
        e.preventDefault()
        setFlipped((f) => !f)
      } else if (e.key === 'Escape') onBack()
    }
    window.addEventListener('keydown', handler)
    return () => window.removeEventListener('keydown', handler)
  })

  if (isLoading) return <PageLoading />

  if (error || !data) {
    return (
      <PageShell title="Flash cards" onBack={onBack}>
        <p className="page-body text-muted">Unable to load flash cards.</p>
      </PageShell>
    )
  }

  if (data.length === 0) {
    return (
      <PageShell title="Flash cards" onBack={onBack}>
        <p className="page-body py-16 text-center text-muted">
          Finish a Lab lesson and its topic will show up here as a card.
        </p>
      </PageShell>
    )
  }

  const position = deck.length ? Math.min(index, deck.length - 1) + 1 : 0

  return (
    <PageShell
      title="Flash cards"
      subtitle={`${data.length} topic${data.length === 1 ? '' : 's'} from finished Lab lessons`}
      onBack={onBack}
    >
      {subjects.length > 1 && (
        <div className="mb-6 flex flex-wrap gap-1">
          {[ALL, ...subjects].map((name) => (
            <Button
              key={name}
              variant={subject === name ? 'default' : 'ghost'}
              size="sm"
              onClick={() => chooseSubject(name)}
              className={subject === name ? undefined : 'text-muted'}
            >
              {name}
            </Button>
          ))}
        </div>
      )}

      {current && (
        <>
          <button
            type="button"
            onClick={() => setFlipped((f) => !f)}
            aria-label={flipped ? 'Show topic' : 'Show the idea'}
            className="block w-full text-left"
          >
            <AnimatePresence mode="wait" initial={false}>
              <motion.div
                key={`${cardKey(current)}-${flipped ? 'back' : 'front'}`}
                initial={{ opacity: 0, rotateX: -8 }}
                animate={{ opacity: 1, rotateX: 0 }}
                exit={{ opacity: 0, rotateX: 8 }}
                transition={{ duration: 0.25, ease }}
                className={cn(
                  'flex min-h-[18rem] flex-col rounded-2xl border border-border p-6 md:p-8',
                  flipped ? 'bg-black/[0.02] dark:bg-white/[0.03]' : 'bg-transparent',
                )}
              >
                <span className="page-label">
                  {current.subject} {current.number}
                  {flipped ? ' · The idea' : ''}
                </span>
                {flipped ? (
                  <p className="page-meta mt-4 max-h-[55vh] overflow-y-auto whitespace-pre-line leading-relaxed text-foreground">
                    {current.idea || 'No summary saved for this lesson.'}
                  </p>
                ) : (
                  <>
                    <p className="page-title mt-auto pt-10">{current.topic}</p>
                    <p className="page-meta mt-auto pt-10 text-muted">Tap to reveal the idea</p>
                  </>
                )}
              </motion.div>
            </AnimatePresence>
          </button>

          <div className="mt-4 flex items-center justify-between gap-2">
            <Button variant="ghost" size="md" onClick={() => go(index - 1)} aria-label="Previous card">
              <ChevronLeft className="h-4 w-4" />
            </Button>
            <span className="page-meta tabular-nums text-muted">
              {position} / {deck.length}
            </span>
            <div className="flex items-center gap-1">
              <Button variant="ghost" size="md" onClick={shuffle} className="text-muted" aria-label="Shuffle">
                <Shuffle className="mr-1.5 h-4 w-4 opacity-60" />
                Shuffle
              </Button>
              <Button variant="ghost" size="md" onClick={() => go(index + 1)} aria-label="Next card">
                <ChevronRight className="h-4 w-4" />
              </Button>
            </div>
          </div>
        </>
      )}

      <div className="mt-14 space-y-8">
        {(subject === ALL ? subjects : [subject]).map((name) => (
          <section key={name}>
            <p className="page-label mb-2">{name}</p>
            <ol>
              {data
                .filter((card) => card.subject === name)
                .map((card) => {
                  const active = current && cardKey(card) === cardKey(current)
                  return (
                    <li key={cardKey(card)}>
                      <button
                        type="button"
                        onClick={() => jumpTo(card)}
                        className={cn(
                          'flex w-full gap-3 rounded-lg px-2 py-1.5 text-left transition-colors hover:bg-black/5 dark:hover:bg-white/5',
                          active ? 'text-foreground' : 'text-muted',
                        )}
                      >
                        <span className="w-6 shrink-0 tabular-nums opacity-60">{card.number}</span>
                        <span>{card.topic}</span>
                      </button>
                    </li>
                  )
                })}
            </ol>
          </section>
        ))}
      </div>
    </PageShell>
  )
}
