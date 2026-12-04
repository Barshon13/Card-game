import React from 'react';
import { formatRank, SUIT_INFO } from '../engine/deck';
import { Card, Suit } from '../engine/types';

interface PlayingCardProps {
  card?: Card | null;
  faceDown?: boolean;
  blueLocked?: boolean;
  selected?: boolean;
  dimmed?: boolean;
  disabled?: boolean;
  highlightGold?: boolean;
  compact?: boolean;
  className?: string;
  onClick?: () => void;
  ariaLabel?: string;
}

/**
 * Crisp inline SVG suit path centered at (0, 0).
 */
function SuitGlyph({ suit, scale = 1, color }: { suit: Suit; scale?: number; color: string }) {
  return (
    <g transform={`scale(${scale})`} fill={color}>
      {suit === 'spades' && (
        <path d="M0 -11 C-4 -6 -10 -1 -10 4 C-10 7.5 -7 9.5 -4.2 9.5 C-2.5 9.5 -1.3 8.6 -0.6 7.5 L-2.8 11.5 L2.8 11.5 L0.6 7.5 C1.3 8.6 2.5 9.5 4.2 9.5 C7 9.5 10 7.5 10 4 C10 -1 4 -6 0 -11 Z" />
      )}
      {suit === 'hearts' && (
        <path d="M0 10.5 C-1.5 8.5 -10 2.5 -10 -3.5 C-10 -7.5 -7 -10 -3.8 -10 C-1.6 -10 -0.4 -8.6 0 -7.4 C0.4 -8.6 1.6 -10 3.8 -10 C7 -10 10 -7.5 10 -3.5 C10 2.5 1.5 8.5 0 10.5 Z" />
      )}
      {suit === 'diamonds' && (
        <path d="M0 -11.5 L9.2 0 L0 11.5 L-9.2 0 Z" />
      )}
      {suit === 'clubs' && (
        <path d="M0 -10.5 C-2.6 -10.5 -4.7 -8.4 -4.7 -5.8 C-4.7 -4.6 -4.2 -3.5 -3.4 -2.7 C-4.1 -3 -4.9 -3.2 -5.8 -3.2 C-8.4 -3.2 -10.5 -1.1 -10.5 1.5 C-10.5 4.1 -8.4 6.2 -5.8 6.2 C-3.6 6.2 -1.8 4.7 -1.2 2.7 L-3.1 11 L3.1 11 L1.2 2.7 C1.8 4.7 3.6 6.2 5.8 6.2 C8.4 6.2 10.5 4.1 10.5 1.5 C10.5 -1.1 8.4 -3.2 5.8 -3.2 C4.9 -3.2 4.1 -3 3.4 -2.7 C4.2 -3.5 4.7 -4.6 4.7 -5.8 C4.7 -8.4 2.6 -10.5 0 -10.5 Z" />
      )}
    </g>
  );
}

/**
 * Ornate Nakshi / Alpona geometric card back rendered completely in SVG.
 */
function CardBackSvg({
  highlightGold,
  blueLocked = false,
}: {
  highlightGold?: boolean;
  blueLocked?: boolean;
}) {
  const gradId = blueLocked ? 'dakBackBlue' : 'dakBackBg';
  const latticeId = blueLocked ? 'dakLatticeBlue' : 'dakLattice';
  const strokeAccent = blueLocked ? '#93C5FD' : '#E5BF59';
  const centerFill = blueLocked ? '#172554' : '#520B10';

  return (
    <svg viewBox="0 0 100 140" className="w-full h-full block" aria-hidden="true">
      <defs>
        <linearGradient id={gradId} x1="0" y1="0" x2="1" y2="1">
          {blueLocked ? (
            <>
              <stop offset="0%" stopColor="#2563EB" />
              <stop offset="52%" stopColor="#1D4ED8" />
              <stop offset="100%" stopColor="#1E3A8A" />
            </>
          ) : (
            <>
              <stop offset="0%" stopColor="#941F27" />
              <stop offset="50%" stopColor="#6D1218" />
              <stop offset="100%" stopColor="#4A0A0E" />
            </>
          )}
        </linearGradient>
        <pattern id={latticeId} width="12" height="12" patternUnits="userSpaceOnUse">
          <path
            d="M6 0 L12 6 L6 12 L0 6 Z"
            fill="none"
            stroke={strokeAccent}
            strokeOpacity="0.28"
            strokeWidth="0.7"
          />
          <circle cx="6" cy="6" r="1.1" fill={strokeAccent} fillOpacity="0.34" />
        </pattern>
      </defs>

      <rect
        x="1"
        y="1"
        width="98"
        height="138"
        rx="8.5"
        fill="#FAF6EC"
        stroke={highlightGold ? '#F3CE67' : blueLocked ? '#93C5FD' : '#D9CFB8'}
        strokeWidth={highlightGold ? '2.5' : '1.5'}
      />

      <rect x="6.5" y="6.5" width="87" height="127" rx="5" fill={`url(#${gradId})`} />
      <rect x="6.5" y="6.5" width="87" height="127" rx="5" fill={`url(#${latticeId})`} />

      <rect
        x="9.5"
        y="9.5"
        width="81"
        height="121"
        rx="3.5"
        fill="none"
        stroke={blueLocked ? '#BFDBFE' : '#E4BE58'}
        strokeWidth="1.2"
        strokeOpacity="0.88"
      />
      <rect
        x="12.5"
        y="12.5"
        width="75"
        height="115"
        rx="2"
        fill="none"
        stroke={blueLocked ? '#93C5FD' : '#E4BE58'}
        strokeWidth="0.6"
        strokeOpacity="0.52"
      />

      {[
        [17, 17],
        [83, 17],
        [17, 123],
        [83, 123],
      ].map(([cx, cy], i) => (
        <g key={i} transform={`translate(${cx}, ${cy})`}>
          <circle r="3" fill={blueLocked ? '#FDE047' : '#E4BE58'} fillOpacity="0.88" />
          <circle r="1.3" fill={centerFill} />
        </g>
      ))}

      {blueLocked ? (
        <g transform="translate(50, 70)">
          <circle
            r="22"
            fill="#0F2460"
            fillOpacity="0.92"
            stroke="#FACC15"
            strokeWidth="1.8"
          />
          {/* Crisp Golden Padlock Icon */}
          <path
            d="M-7 -3 V-8 A7 7 0 0 1 7 -8 V-3"
            fill="none"
            stroke="#FDE047"
            strokeWidth="2.8"
            strokeLinecap="round"
          />
          <rect
            x="-10"
            y="-3"
            width="20"
            height="15"
            rx="3.2"
            fill="#FACC15"
            stroke="#FEF08A"
            strokeWidth="0.8"
          />
          <circle cx="0" cy="3.5" r="2.1" fill="#1E3A8A" />
          <rect x="-1" y="4.5" width="2" height="4.2" rx="0.8" fill="#1E3A8A" />
        </g>
      ) : (
        <g transform="translate(50, 70)">
          <polygon
            points="0,-24 16,0 0,24 -16,0"
            fill="#520B10"
            stroke="#E4BE58"
            strokeWidth="1.25"
          />
          <polygon
            points="0,-17 11,0 0,17 -11,0"
            fill="none"
            stroke="#F5D77F"
            strokeWidth="0.8"
            strokeOpacity="0.85"
          />
          <circle r="6.5" fill="#E4BE58" />
          <circle r="4.2" fill="#6B1218" />
          <circle r="1.8" fill="#F5D77F" />
        </g>
      )}
    </svg>
  );
}

function CourtCenterArt({ rank, suit, color }: { rank: 11 | 12 | 13; suit: Suit; color: string }) {
  const accentGold = '#C89B2B';
  return (
    <g transform="translate(52, 74)">
      <rect
        x="-25"
        y="-39"
        width="50"
        height="78"
        rx="4"
        fill="#F6F1E3"
        stroke={accentGold}
        strokeWidth="1.2"
      />
      <rect
        x="-22"
        y="-36"
        width="44"
        height="72"
        rx="2.5"
        fill="none"
        stroke={color}
        strokeOpacity="0.22"
        strokeWidth="0.8"
      />

      {rank === 13 && (
        <g transform="translate(0, -13)">
          <path
            d="M-14 8 L-17 -7 L-7 0 L0 -12 L7 0 L17 -7 L14 8 Z"
            fill={accentGold}
            stroke="#7A570C"
            strokeWidth="0.9"
          />
          <rect x="-14" y="8" width="28" height="4" rx="1" fill={color} />
          <circle cx="0" cy="-13" r="2" fill={color} />
        </g>
      )}
      {rank === 12 && (
        <g transform="translate(0, -13)">
          <path
            d="M-13 7 C-13 -3 -7 -8 0 -12 C7 -8 13 -3 13 7 Z"
            fill={accentGold}
            stroke="#7A570C"
            strokeWidth="0.9"
          />
          <path d="M-13 7 L13 7 L11 11 L-11 11 Z" fill={color} />
          <circle cx="0" cy="-4" r="2.6" fill="#FCFBF7" />
        </g>
      )}
      {rank === 11 && (
        <g transform="translate(0, -13)">
          <path
            d="M0 -12 L12 -6 L10 6 L0 13 L-10 6 L-12 -6 Z"
            fill={accentGold}
            stroke="#7A570C"
            strokeWidth="0.9"
          />
          <path d="M0 -7 L6.5 -3 L0 8 L-6.5 -3 Z" fill={color} />
        </g>
      )}

      <g transform="translate(0, 17)">
        <SuitGlyph suit={suit} scale={1.3} color={color} />
      </g>
    </g>
  );
}

export const PlayingCard: React.FC<PlayingCardProps> = ({
  card,
  faceDown = false,
  blueLocked = false,
  selected = false,
  dimmed = false,
  disabled = false,
  highlightGold = false,
  compact = false,
  className = '',
  onClick,
  ariaLabel,
}) => {
  const showBack = faceDown || !card;
  const suitMeta = card ? SUIT_INFO[card.suit] : null;
  const rankText = card ? formatRank(card.rank) : '';
  const isCourt = card ? card.rank >= 11 && card.rank <= 13 : false;
  const isAce = card ? card.rank === 14 : false;

  const content = showBack ? (
    <CardBackSvg highlightGold={highlightGold || selected} blueLocked={blueLocked} />
  ) : (
    <svg viewBox="0 0 100 140" className="w-full h-full block" aria-hidden="true">
      {/* Crisp High-Contrast Ivory Card Stock */}
      <rect
        x="1"
        y="1"
        width="98"
        height="138"
        rx="8.5"
        fill="#FFFFFF"
        stroke={selected || highlightGold ? '#E7BD4B' : '#CFC7B6'}
        strokeWidth={selected || highlightGold ? '2.8' : '1.4'}
      />

      <rect
        x="2.5"
        y="2.5"
        width="95"
        height="135"
        rx="7.5"
        fill="none"
        stroke="#FFFFFF"
        strokeOpacity="0.9"
        strokeWidth="0.8"
      />

      {/* Large High-Contrast Top-Left Corner Index for instant mobile fanned reading */}
      <g transform="translate(17, 25)">
        <text
          x="0"
          y="0"
          textAnchor="middle"
          fontFamily="ui-sans-serif, system-ui, -apple-system, sans-serif"
          fontWeight="900"
          fontSize={rankText === '10' ? '21.5' : '24.5'}
          letterSpacing={rankText === '10' ? '-1.6' : '-0.4'}
          fill={suitMeta!.colorHex}
        >
          {rankText}
        </text>
        <g transform="translate(0, 16)">
          <SuitGlyph suit={card!.suit} scale={0.92} color={suitMeta!.colorHex} />
        </g>
      </g>

      {/* Bottom-Right Rotated Index */}
      {!compact && (
        <g transform="translate(84, 118) rotate(180)">
          <text
            x="0"
            y="0"
            textAnchor="middle"
            fontFamily="ui-sans-serif, system-ui, -apple-system, sans-serif"
            fontWeight="800"
            fontSize={rankText === '10' ? '18.5' : '21'}
            letterSpacing={rankText === '10' ? '-1.2' : '0'}
            fill={suitMeta!.colorHex}
          >
            {rankText}
          </text>
          <g transform="translate(0, 14)">
            <SuitGlyph suit={card!.suit} scale={0.76} color={suitMeta!.colorHex} />
          </g>
        </g>
      )}

      {/* Center Artwork */}
      {isAce ? (
        <g transform="translate(52, 76)">
          <circle
            r="23"
            fill="none"
            stroke={card!.suit === 'spades' ? '#C89B2B' : suitMeta!.colorHex}
            strokeOpacity={card!.suit === 'spades' ? '0.68' : '0.18'}
            strokeWidth="1.2"
          />
          <SuitGlyph suit={card!.suit} scale={1.9} color={suitMeta!.colorHex} />
        </g>
      ) : isCourt ? (
        <CourtCenterArt
          rank={card!.rank as 11 | 12 | 13}
          suit={card!.suit}
          color={suitMeta!.colorHex}
        />
      ) : (
        <g transform="translate(52, 78)">
          <SuitGlyph suit={card!.suit} scale={1.72} color={suitMeta!.colorHex} />
        </g>
      )}
    </svg>
  );

  const filterShadowClass = dimmed
    ? 'dak-card-dimmed'
    : selected
      ? 'dak-card-selected-shadow'
      : highlightGold
        ? 'dak-card-gold-glow'
        : 'dak-card-shadow';

  const interactiveClass = onClick
    ? 'cursor-pointer focus-visible:outline-2 focus-visible:outline-[#F3CE67] focus-visible:outline-offset-2'
    : '';

  const combined = `relative block p-0 border-0 bg-transparent rounded-[9px] transition-[transform,filter,opacity] duration-150 ease-out will-change-transform ${filterShadowClass} ${interactiveClass} ${className}`;

  if (onClick) {
    return (
      <button
        type="button"
        onClick={onClick}
        disabled={disabled}
        aria-label={ariaLabel}
        aria-pressed={selected}
        className={combined}
      >
        {content}
      </button>
    );
  }

  return <div className={combined}>{content}</div>;
};
