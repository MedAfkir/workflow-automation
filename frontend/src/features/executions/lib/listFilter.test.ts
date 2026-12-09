import { expect, test } from 'vitest';

import {
  addressSearch,
  fieldTextFromAddress,
  parseListFilter,
} from '@/features/executions/lib/listFilter';

test.each([
  ['NoFilter', ''],
  [
    'EveryKey',
    'state:FAILED state:KILLED workflow:greet namespace:prod trigger:WEBHOOK execution:7f3a sync',
  ],
  ['RepeatedKeysAndSeveralWords', 'workflow:greet workflow:sync billing sync'],
  ['CharactersAnAddressEncodes', 'a&b c+d e=f #g 100% h,i %2C j?k/l'],
  ['ColonsInValuesAndUnknownKeys', 'workflow:a:b :c unknown:key'],
])('shouldReadBackTheFilterItsAddressWasWrittenFromWith%s', (_, fieldText) => {
  const filter = parseListFilter(fieldText);

  expect(parseListFilter(fieldTextFromAddress(addressSearch(filter)))).toEqual(filter);
});

test('shouldReadRepeatedStatesLikeTheApiAndIgnoreParametersTheFieldCannotWrite', () => {
  expect(fieldTextFromAddress('?state=FAILED&state=KILLED,SUCCESS&limit=10&foo=bar')).toBe(
    'state:FAILED state:KILLED state:SUCCESS',
  );
});
