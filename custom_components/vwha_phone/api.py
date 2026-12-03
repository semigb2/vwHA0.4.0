"""Authenticated phone API. Commands are never retried with a new identifier."""
import asyncio
import uuid

import aiohttp


class BridgeError(Exception):
    """Phone communication or command outcome error."""


class BridgeAuthError(BridgeError):
    """Invalid bridge token."""


class BridgeCommandError(BridgeError):
    """A known phone outcome, distinct from a network failure."""


class BridgeRequestError(BridgeError):
    """The phone rejected the request before a job was accepted."""


COMMAND_ERRORS = {
    'save_sent_limit_not_confirmed': 'Zapis limitu wysłano, ale aplikacja VW nie potwierdziła docelowej wartości w ciągu 45 sekund.',
    'save_sent_readback_unavailable': 'Zapis limitu wysłano, ale nie udało się ponownie odczytać ustawień.',
    'app_refused_after_save': 'Po zapisie aplikacja VW zgłosiła odmowę. Sprawdź komunikat na telefonie.',
    'rating_prompt_requires_attention': 'Prośba o ocenę aplikacji blokuje obsługę. Zamknij ją na telefonie, np. wybierając Nie teraz.',
    'energy_warning_requires_attention': 'Aplikacja VW wyświetla ostrzeżenie o zużyciu energii. Sprawdź i obsłuż je na telefonie.',
    'app_dialog_requires_attention': 'Okno aplikacji VW wymaga uwagi. Sprawdź komunikat na telefonie.',
    'existing_unsaved_change_finish_it_in_app': 'W aplikacji VW jest niezapisana zmiana. Zakończ ją na telefonie przed kolejną komendą.',
    'slider_readback_mismatch_change_not_saved_check_app': 'Suwak nie wskazał żądanej wartości. Zmiana nie została zapisana; sprawdź ustawienia na telefonie.',
    'settings_not_recognised': 'Nie udało się otworzyć ustawień ładowania. Sprawdź ekran aplikacji VW.',
    'unlock_phone_and_enable_vwha_accessibility': 'Odblokuj telefon i sprawdź, czy usługa dostępności vwHA jest włączona.',
}


def command_error(job, identifier):
    result = job.get('result')
    result = result if isinstance(result, dict) else {}
    reason = result.get('error', job.get('error'))
    reason = reason if isinstance(reason, str) else None
    message = COMMAND_ERRORS.get(reason, 'Telefon nie potwierdził wykonania komendy. Sprawdź aplikację VW.')
    target, observed = result.get('requested_percent'), result.get('observed_percent')
    if type(target) in (int, float) and 50 <= target <= 100:
        message += f' Żądano {target:g}%.'
    if type(observed) in (int, float) and 0 <= observed <= 100:
        message += f' Odczytano {observed:g}%.'
    if result.get('submitted') is True or job.get('status') in ('unknown', 'unknown_after_restart'):
        message += ' Nie ponawiaj bez sprawdzenia wyniku w VW.'
    return BridgeCommandError(f'{message} ID: {identifier}')


class PhoneClient:
    def __init__(self, session, host, port, token):
        self.session = session
        self.base = f'http://{host}:{port}'
        self.token = token
        self.lock = asyncio.Lock()

    async def request(self, path, body=None):
        try:
            async with self.session.request(
                'POST' if body is not None else 'GET', self.base + path,
                headers={'X-Token': self.token}, json=body,
                timeout=aiohttp.ClientTimeout(total=200 if path.startswith('/v1/state/full') else 15),
            ) as response:
                if response.status == 403:
                    raise BridgeAuthError('invalid_token')
                data = await response.json()
                if not isinstance(data, dict):
                    raise BridgeError('invalid_phone_response')
                if response.status >= 400:
                    reason = data.get('error')
                    messages = {
                        'another_command_is_running': 'Telefon wykonuje już inną komendę. Poczekaj na jej zakończenie.',
                        'charge_limit_must_be_50_60_70_80_90_or_100': 'Limit ładowania musi wynosić 50–100%, co 10 punktów procentowych.',
                        'id_already_used_with_different_request': 'Identyfikator komendy został już użyty z innymi parametrami.',
                    }
                    message = messages.get(reason) if isinstance(reason, str) else None
                    raise BridgeRequestError(message or f'API telefonu odrzuciło żądanie (HTTP {response.status}).')
                return data
        except (aiohttp.ClientError, TimeoutError, ValueError) as error:
            raise BridgeError('phone_connection_failed') from error

    async def command(self, action, **parameters):
        identifier = uuid.uuid4().hex
        async with self.lock:
            try:
                job = await self.request('/v1/commands', {'id': identifier, 'action': action, **parameters})
                for _ in range(150):
                    if job.get('status') not in ('pending', 'running'):
                        if job.get('status') != 'app_confirmed':
                            raise command_error(job, identifier)
                        return job.get('result', {})
                    await asyncio.sleep(2)
                    job = await self.request('/v1/commands/' + identifier)
            except BridgeAuthError:
                raise
            except (BridgeCommandError, BridgeRequestError):
                # Preserve the specific phone reason instead of hiding it as a transport error.
                raise
            except BridgeError as error:
                raise BridgeError(f'Utracono połączenie podczas ustalania wyniku komendy. Sprawdź aplikację VW przed ponowieniem. ID: {identifier}') from error
            raise BridgeError(f'Komenda nadal trwa. Nie ponawiaj jej; sprawdź wynik w aplikacji VW. ID: {identifier}')
