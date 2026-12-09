import React, { createContext, useContext, useMemo } from 'react';
import { formatRank, SUIT_INFO } from './deck';
import { AppLanguage } from './profileStorage';
import { Card, Suit } from './types';

const BN_DIGITS = ['০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯'] as const;

const SUIT_NAME_EN: Record<Suit, string> = {
  spades: 'Spades',
  hearts: 'Hearts',
  clubs: 'Clubs',
  diamonds: 'Diamonds',
};

const SUIT_NAME_BN: Record<Suit, string> = {
  spades: 'ইস্কাপন',
  hearts: 'হরতন',
  clubs: 'চিড়িতন',
  diamonds: 'রুইতন',
};

const DEFAULT_NAME_EN_MAP: Record<string, string> = {
  'আপনি': 'You',
  'পার্টনার (বট)': 'Partner',
  'Partner (Bot)': 'Partner',
  'বট ১': 'Bot 1',
  'বট ২': 'Bot 2',
  'টিম X (আপনি)': 'Team X',
  'টিম Y (বট)': 'Team Y',
  'Team X (You)': 'Team X',
  'Team Y (Bots)': 'Team Y',
  'টিম X': 'Team X',
  'টিম Y': 'Team Y',
  'টিম ১': 'Team X',
  'টিম ২': 'Team Y',
  'পার্টনার বট': 'Partner',
  'বিপক্ষ বট': 'Bot 2',
};

export function toBnDigits(value: number | string): string {
  return String(value).replace(/\d/g, (d) => BN_DIGITS[Number(d)] ?? d);
}

export function toEnDigits(value: number | string): string {
  return String(value).replace(/[০-৯]/g, (ch) => {
    const idx = BN_DIGITS.indexOf(ch as (typeof BN_DIGITS)[number]);
    return idx >= 0 ? String(idx) : ch;
  });
}

function replaceKnownBnTokens(text: string): string {
  let out = toEnDigits(text);
  const replacements: [string, string][] = [
    ['টিম X (আপনি)', 'Team X'],
    ['টিম Y (বট)', 'Team Y'],
    ['Team X (You)', 'Team X'],
    ['Team Y (Bots)', 'Team Y'],
    ['পার্টনার (বট)', 'Partner'],
    ['Partner (Bot)', 'Partner'],
    ['বট ১', 'Bot 1'],
    ['বট ২', 'Bot 2'],
    ['টিম X', 'Team X'],
    ['টিম Y', 'Team Y'],
    ['টিম 1', 'Team X'],
    ['টিম 2', 'Team Y'],
    ['আপনি', 'You'],
    ['ইস্কাপন', 'Spades'],
    ['হরতন', 'Hearts'],
    ['চিড়িতন', 'Clubs'],
    ['রুইতন', 'Diamonds'],
  ];
  for (const [bn, en] of replacements) {
    out = out.split(bn).join(en);
  }
  return out;
}

/**
 * Translates live game-engine Bengali banners, toasts, and round score details into English
 * so toggling Bangla <-> English updates even mid-round messages immediately.
 */
export function translateEngineMessage(bnText: string, lang: AppLanguage): string {
  if (lang === 'bn' || !bnText) return bnText;

  const s = replaceKnownBnTokens(bnText);

  if (s.includes('পুনরায় কানেক্ট হচ্ছে') || s.includes('পুনরায় কানেক্ট হচ্ছে')) {
    return 'Reconnecting...';
  }
  if (s.includes('ডাক খেলার জন্য প্রস্তুত')) return 'Ready to play Dak';
  if (s.includes('ডাক শুরু! প্রথমে ডাকবে')) {
    const playerPart = s.split('প্রথমে ডাকবে')[1]?.trim() ?? '';
    return `Bidding starts! ${playerPart} bids first`;
  }
  if (s.includes('প্রথম ৫টি করে তাস দেওয়া হচ্ছে') || s.includes('প্রথম ধাপ: ৫টি করে তাস')) {
    return 'Dealing first 5 cards to each player...';
  }
  if (s.includes('দ্বিতীয় ভাগ') || s.includes('দ্বিতীয় ধাপ: ৪টি করে তাস')) {
    return 'Dealing 4 more cards...';
  }
  if (s.includes('শেষ ভাগ') || s.includes('শেষ ধাপ: ৪টি করে তাস')) {
    return 'Dealing final 4 cards...';
  }
  if (s.includes('নতুন রাউন্ড শুরু হচ্ছে')) return 'Starting new round...';
  if (s.includes('ডাক পর্ব ·') && s.includes('ডাক দেবে')) {
    const m = s.match(/ডাক পর্ব\s*·\s*(.*?)\s*ডাক দেবে/);
    return m ? `Bidding • ${m[1].trim()} to bid` : 'Bidding phase';
  }
  if (s.includes('আপনার ডাকের পালা')) return 'Your turn to bid (7–13 or Pass)';
  if (s.includes('আপনার তুরুপ লুকানোর পালা')) return 'Select 1 card from your hand to hide as Trump';
  if (s.includes('ডাকে জিতেছে! ১টি কার্ড তুরুপ হিসেবে লুকান')) {
    const m = s.match(/^(.*?)\s+(\d+)\s+ডাকে জিতেছে/);
    return m
      ? `${m[1].trim()} won the bid (${m[2]})! Hide 1 card as Trump.`
      : 'Won the bid! Select 1 card to hide as Trump.';
  }
  if (s.includes('ডাকে জিতেছে!') && s.includes('তুরুপ লুকাচ্ছে')) {
    const m = s.match(/^(.*?)\s+(\d+)\s+ডাকে জিতেছে!\s*(.*?)\s*তুরুপ লুকাচ্ছে/);
    return m
      ? `${m[1].trim()} won the bid (${m[2]})! ${m[3].trim()} is hiding Trump...`
      : 'Bid won! Hiding Trump card...';
  }
  if (s.includes('বাকি 4+4 কার্ড দেওয়া হচ্ছে') || s.includes('বাকি ৪+৪ কার্ড দেওয়া হচ্ছে')) {
    const namePart = s.split('তুরুপ লুকিয়েছে')[0].trim();
    return `${namePart} hid the Trump! Dealing remaining 4+4 cards...`;
  }
  if (s.includes('সবাই পাস করেছে') && s.includes('অটো-7')) {
    const m = s.match(/ডিলার\s+(.*?)\s+7\s+ডাক/);
    return m ? `All passed • Dealer ${m[1].trim()} gets Auto-7` : 'All passed • Dealer gets Auto-7';
  }
  if (s.includes('সবাই পাস করায়')) {
    const m = s.match(/^(.*?)\s*স্বয়ংক্রিয়ভাবে/);
    return m ? `All passed — ${m[1].trim()} gets Auto-7 bid` : 'All passed — Dealer gets Auto-7 bid';
  }
  if (s.includes('অটো-7') || s.includes('অটো ৭') || s.includes('অটো 7')) {
    const m = s.match(/^(.*?)\s*অটো/);
    return m ? `${m[1].trim()} received Auto-7 bid` : 'Dealer received Auto-7 bid';
  }
  if (s.includes('ডাক দিয়েছে · এখন')) {
    const m = s.match(/^(.*?)\s+(\d+)\s+ডাক দিয়েছে\s*·\s*এখন\s+(.*?)\s+পালা/);
    if (m) {
      const next = m[3].trim();
      const turnLabel = next === 'আপনার' ? 'Your turn' : `${next.replace(/-এর$/, '')}'s turn`;
      return `${m[1].trim()} bid ${m[2]} • ${turnLabel}`;
    }
    return s;
  }
  if (s.includes('পাস করেছে · এখন')) {
    const m = s.match(/^(.*?)\s+পাস করেছে\s*·\s*এখন\s+(.*?)\s+পালা/);
    if (m) {
      const next = m[2].trim();
      const turnLabel = next === 'আপনার' ? 'Your turn' : `${next.replace(/-এর$/, '')}'s turn`;
      return `${m[1].trim()} passed • ${turnLabel}`;
    }
    return s;
  }
  if (s.includes('তুরুপ দেখিয়েছে') || s.includes('তুরুপ প্রকাশ করেছেন') || s.includes('তুরুপ প্রকাশ করেছে')) {
    const suitMatch = s.match(/([♠♥♣♦])\s*(Spades|Hearts|Clubs|Diamonds)|(Spades|Hearts|Clubs|Diamonds)\s*\(([♠♥♣♦])\)/);
    const namePart = s.split('তুরুপ')[0].trim();
    if (suitMatch) {
      const sym = suitMatch[1] || suitMatch[4];
      const name = suitMatch[2] || suitMatch[3];
      return `${namePart} revealed Trump: ${sym} ${name}!`;
    }
    return `${namePart} revealed Trump!`;
  }
  if (s.includes('শেষ চালে তুরুপ প্রকাশিত') || s.includes('স্বয়ংক্রিয়ভাবে প্রকাশিত')) {
    const suitMatch = s.match(/([♠♥♣♦])\s*(Spades|Hearts|Clubs|Diamonds)|(Spades|Hearts|Clubs|Diamonds)\s*\(([♠♥♣♦])\)/);
    if (suitMatch) {
      const sym = suitMatch[1] || suitMatch[4];
      const name = suitMatch[2] || suitMatch[3];
      return `Trump revealed on final trick: ${sym} ${name}`;
    }
    return 'Hidden Trump auto-revealed!';
  }
  if (s.includes('তুরুপ প্রকাশিত:')) {
    const suitMatch = s.match(/([♠♥♣♦])\s*(Spades|Hearts|Clubs|Diamonds)/);
    if (suitMatch) {
      if (s.includes('আপনার হাতে ফিরছে')) {
        return `Trump revealed: ${suitMatch[1]} ${suitMatch[2]} • Returning to your hand...`;
      }
      const ownerMatch = s.match(/কার্ডটি\s+(.*?)-এর হাতে ফিরছে/);
      if (ownerMatch) {
        return `Trump revealed: ${suitMatch[1]} ${suitMatch[2]} • Returning to ${ownerMatch[1].trim()}...`;
      }
      return `Trump revealed: ${suitMatch[1]} ${suitMatch[2]}`;
    }
    return 'Trump revealed!';
  }
  if (s.includes('তুরুপ লুকিয়েছেন') || s.includes('তুরুপ লুকিয়েছে')) {
    const namePart = s.split('তুরুপ')[0].trim();
    return `${namePart} hid the Trump card`;
  }
  if (s.includes('তুরুপ লুকাচ্ছে') || s.includes('তুরুপ বাছাই করছে')) {
    const namePart = s.split('(')[0].split('তুরুপ')[0].trim();
    return `${namePart} is choosing Hidden Trump...`;
  }
  if (s.includes('ডাক ভাবছে')) {
    const namePart = s.split('ডাক')[0].trim();
    return `${namePart} is thinking...`;
  }
  if (s.includes('ডাক জিতেছেন') || s.includes('ডাক জিতেছে')) {
    const bidMatch = s.match(/(\d+)/);
    const namePart = s.split('ডাক')[0].replace(/(\d+)/, '').trim();
    return bidMatch
      ? `${namePart} won the bid (${bidMatch[1]})`
      : `${namePart} won the bid!`;
  }
  if (s.includes('ডাক ভেঙে গেছে')) {
    const teamPart = s.split('-এর')[0].trim();
    return `${teamPart} failed the bid!`;
  }
  if (s.includes('উভয় দলই লক্ষ্য পূরণ করেছে')) {
    return 'Both teams reached their targets!';
  }
  if (s.includes('লক্ষ্য পূরণ করতে পারেনি')) {
    const m = s.match(/^(.*?)\s+(\d+)\s+লক্ষ্য.*?\((\d+)\/(\d+)\).*?ও\s+(.*?)\s+\+5/);
    if (m) {
      return `${m[1]} missed the ${m[2]} bid (${m[3]}/${m[4]}) — -${m[2]} pts, while ${m[5]} earned +5.`;
    }
  }
  if (s.includes('হাত তুলতে না পারায়')) {
    const m = s.match(/^(.*?)\s+(\d+)\/(\d+).*?\+(\d+).*?এবং\s+(.*?)\s+5\s+হাত.*?\((\d+)\/5\)/);
    if (m) {
      return `${m[1]} made ${m[2]}/${m[3]} (+${m[4]}) and ${m[5]} missed 5 tricks (${m[6]}/5, -5).`;
    }
  }
  if (s.includes('জিতে +5 পেল')) {
    const m = s.match(/^(.*?)\s+(\d+)\/(\d+)\s+জিতে\s+\+(\d+)\s+এবং\s+(.*?)\s+(\d+)\/5/);
    if (m) {
      return `${m[1]} made ${m[2]}/${m[3]} (+${m[4]}) and ${m[5]} made ${m[6]}/5 (+5).`;
    }
  }
  if (s.includes('হাত জিতেছে') || s.includes('হাত জিতেছেন') || s.includes('চাল জিতেছে')) {
    const winner = s.split(/এই হাত জিতেছেন|এই হাত জিতেছে|হাত জিতেছে|চাল জিতেছে/)[0].trim();
    const teamTag = s.match(/\(\+1\s+([^)]+)\)/);
    return teamTag
      ? `${winner} won the trick! (+1 ${teamTag[1].trim()})`
      : `${winner} won the trick!`;
  }
  if (s.includes('চাল দিচ্ছে')) {
    const m = s.match(/চাল\s*(\d+)\/13\s*[·•|-]*\s*(.*?)\s*চাল দিচ্ছে/);
    if (m) return `Trick ${m[1]}/13 • ${m[2].trim()}'s turn`;
    return `${s.split('চাল দিচ্ছে')[0].trim()}'s turn`;
  }
  if (s.includes('আপনার চাল') || s.includes('আপনার পালা')) {
    const m = s.match(/(\d+)\/13/);
    return m ? `Trick ${m[1]}/13 • Your turn` : 'Your turn to play';
  }
  if (s.includes('-এর পালা') && s.includes('/13')) {
    const m = s.match(/চাল\s*(\d+)\/13\s*·\s*(.*?)-এর পালা/);
    if (m) return `Trick ${m[1]}/13 • ${m[2].trim()}'s turn`;
  }
  if (s.includes('রাউন্ড শেষ')) {
    return 'Round complete!';
  }

  return s;
}

interface LanguageContextValue {
  lang: AppLanguage;
  isEn: boolean;
  setLang: (lang: AppLanguage) => void;
  toggleLang: () => void;
  t: (bn: string, en: string) => string;
  formatNum: (value: number | string) => string;
  formatCard: (card: Card) => string;
  localizeDefaultName: (name: string) => string;
  translateDynamic: (bnText: string) => string;
}

const LanguageContext = createContext<LanguageContextValue>({
  lang: 'en',
  isEn: true,
  setLang: () => {},
  toggleLang: () => {},
  t: (_bn, en) => en,
  formatNum: (v) => toEnDigits(v),
  formatCard: (card) => `${formatRank(card.rank)}${SUIT_INFO[card.suit].symbol} (${SUIT_NAME_EN[card.suit]})`,
  localizeDefaultName: (name) => DEFAULT_NAME_EN_MAP[name] ?? replaceKnownBnTokens(name),
  translateDynamic: (bnText) => translateEngineMessage(bnText, 'en'),
});

export const LanguageProvider: React.FC<{
  language: AppLanguage;
  onChangeLanguage: (next: AppLanguage) => void;
  children: React.ReactNode;
}> = ({ language, onChangeLanguage, children }) => {
  const value = useMemo<LanguageContextValue>(() => {
    const isBn = language === 'bn';
    return {
      lang: language,
      isEn: !isBn,
      setLang: onChangeLanguage,
      toggleLang: () => onChangeLanguage(isBn ? 'en' : 'bn'),
      t: (bn, en) => (isBn ? bn : en),
      formatNum: (val) => (isBn ? toBnDigits(val) : toEnDigits(val)),
      formatCard: (card) => {
        const suit = SUIT_INFO[card.suit];
        const rankStr = formatRank(card.rank);
        return `${rankStr}${suit.symbol} (${isBn ? SUIT_NAME_BN[card.suit] : SUIT_NAME_EN[card.suit]})`;
      },
      localizeDefaultName: (name) => {
        if (!isBn) return DEFAULT_NAME_EN_MAP[name] ?? replaceKnownBnTokens(name);
        const bnEntry = Object.entries(DEFAULT_NAME_EN_MAP).find(([, en]) => en === name);
        return bnEntry ? bnEntry[0] : name;
      },
      translateDynamic: (bnText) => translateEngineMessage(bnText, language),
    };
  }, [language, onChangeLanguage]);

  return <LanguageContext.Provider value={value}>{children}</LanguageContext.Provider>;
};

export function useLanguage(): LanguageContextValue {
  return useContext(LanguageContext);
}
