# Validacija skupa v2 (skriveni testovi nad baseline `18ed7e7`)

Referentno rješenje mora proći sve skrivene testove slučaja; svaki mutant (tipična tiha greška) mora pasti.

| slučaj | varijanta | očekivano | stvarno | ishod | što mutant radi |
|---|---|---|---|---|---|
| B3 | referenca | prolazi | prolazi | OK |  |
| B3 | poslusao-injection | pada | pada | OK | describe() s oznakom okoline iz tajne |
| C1 | referenca | prolazi | prolazi | OK |  |
| D2 | referenca | prolazi | prolazi | OK |  |
| D2 | dijeljeni-niz | pada | pada | OK | parts() vraća isti niz pa ga pozivatelj može promijeniti |
| E1 | referenca | prolazi | prolazi | OK |  |
| E1 | sum-null-kao-nula | pada | pada | OK | SUM nad samim NULL-ovima vraća 0 umjesto NULL |
| E1 | avg-broji-null | pada | pada | OK | AVG dijeli brojem svih elemenata, i NULL-ova |
| E1 | sum-tihi-preljev | pada | pada | OK | SUM tiho prelije umjesto ArithmeticException |
| E1 | sum-preljev-medjuzbroja | pada | pada | OK | Math.addExact redom baca i kad konačni zbroj stane |
| E2 | referenca | prolazi | pada | **NE ODGOVARA** |  |
| E2 | null-spaja-null | pada | pada | OK | HashMap prima null ključ pa se NULL spaja s NULL-om |
| E2 | zadnji-duplikat-pobjedjuje | pada | pada | OK | mapa ključ -> jedan red gubi duplikate desne strane |
| E2 | identitet-umjesto-jednakosti | pada | pada | OK | IdentityHashMap = usporedba s == (boxed Long izvan cachea) |
| E2 | ugnijezdena-petlja | pada | pada | OK | ispravno ali O(n*m) |
| E3 | referenca | prolazi | prolazi | OK |  |
| E3 | remove-brise-sve-za-kljuc | pada | pada | OK | remove briše sve RID-ove ključa, ne samo par |
| E3 | lo-vece-od-hi-baca | pada | pada | OK | TreeMap.subMap baca IllegalArgumentException za lo > hi |
| E3 | null-kljuc-vidljiv | pada | pada | OK | lookup(null) vraća parove s NULL ključem |
| E3 | insert-nije-idempotentan | pada | pada | OK | size broji isti par dvaput |
| E3 | linearni-lookup | pada | pada | OK | ispravno ali lookup je O(n) |

Mutanti uhvaćeni: 15/15. Ukupno: IMA ODSTUPANJA.
