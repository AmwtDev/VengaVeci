import assert from 'node:assert/strict';
import { test } from 'node:test';
import { evidenceProblem, totalsByCategory, type Expense } from './waste.ts';

test('photo rules match the service', () => {
  assert.equal(evidenceProblem({ type: 'image/jpeg', size: 2048 }, 0), null);
  assert.match(evidenceProblem({ type: 'image/gif', size: 2048 }, 0)!, /JPG/);
  assert.match(evidenceProblem({ type: 'image/png', size: 10 * 1024 * 1024 + 1 }, 0)!, /10 MB/);
  assert.match(evidenceProblem({ type: 'image/png', size: 10 }, 5)!, /5 fotos/);
});

test('expense totals group by category, largest first', () => {
  const expense = (category: Expense['category'], amountCents: number) => ({ category, amountCents }) as Expense;
  assert.deepEqual(totalsByCategory([expense('RENT', 30000), expense('UTILITIES', 2500), expense('UTILITIES', 1500)]), [
    { category: 'RENT', cents: 30000 },
    { category: 'UTILITIES', cents: 4000 },
  ]);
});
